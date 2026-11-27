#include "offline_gallery.h"
#include "machine_state.h"
#include <LittleFS.h>
#include <cctype>
#include <cstring>
#include <plotter_protocol.h>

namespace plotter {

namespace {

constexpr const char* GALLERY_DIR = "/plt";

bool isAllowedFilenameChar(char ch) {
    return std::isalnum(static_cast<unsigned char>(ch)) || ch == '_' || ch == '-' || ch == '.';
}

}

OfflineGallery gOfflineGallery;

bool OfflineGallery::initialize() {
    if (fileMutex == nullptr) {
        fileMutex = xSemaphoreCreateMutex();
    }
    mounted = LittleFS.begin(true);
    if (mounted && !LittleFS.exists(GALLERY_DIR)) {
        LittleFS.mkdir(GALLERY_DIR);
    }
    return mounted;
}

bool OfflineGallery::isMounted() const {
    return mounted;
}

uint32_t OfflineGallery::freeBytes() const {
    if (!mounted) {
        return 0U;
    }
    const size_t total = LittleFS.totalBytes();
    const size_t used = LittleFS.usedBytes();
    return (total > used) ? static_cast<uint32_t>(total - used) : 0U;
}

bool OfflineGallery::resolveSafeFilePath(const char* rawName, String& outPath) const {
    if (rawName == nullptr || rawName[0] == '\0') {
        return false;
    }
    const size_t length = std::strlen(rawName);
    if (length < 5U || length > 48U) {
        return false;
    }
    if (std::strstr(rawName, "..") != nullptr) {
        return false;
    }
    for (size_t i = 0U; i < length; ++i) {
        if (!isAllowedFilenameChar(rawName[i])) {
            return false;
        }
    }
    if (std::strcmp(rawName + length - 4U, ".plt") != 0) {
        return false;
    }
    outPath = String(GALLERY_DIR) + "/" + String(rawName);
    return true;
}

String OfflineGallery::extractBaseName(const char* path) const {
    const char* slash = std::strrchr(path, '/');
    return String((slash != nullptr) ? (slash + 1) : path);
}

bool OfflineGallery::readHeaderFromFile(File& file, PlotterFileHeader& outHeader) const {
    if (!file || file.size() < sizeof(PlotterFileHeader)) {
        return false;
    }
    file.seek(0);
    if (file.read(reinterpret_cast<uint8_t*>(&outHeader), sizeof(PlotterFileHeader)) != sizeof(PlotterFileHeader)) {
        return false;
    }
    const bool magicValid =
        outHeader.magic[0] == 'P' &&
        outHeader.magic[1] == 'L' &&
        outHeader.magic[2] == 'T' &&
        outHeader.magic[3] == '1';
    return magicValid && outHeader.protocol_version == PLOTTER_PROTOCOL_VERSION;
}

String OfflineGallery::buildFileListJson() const {
    if (!mounted) {
        return String("[]");
    }
    File dir = LittleFS.open(GALLERY_DIR);
    if (!dir || !dir.isDirectory()) {
        return String("[]");
    }

    String json = "[";
    bool first = true;
    File entry = dir.openNextFile();
    while (entry) {
        if (!entry.isDirectory()) {
            PlotterFileHeader header{};
            const bool hasHeader = readHeaderFromFile(entry, header);
            if (!first) {
                json += ",";
            }
            first = false;
            json += "{\"name\":\"";
            json += extractBaseName(entry.name());
            json += "\",\"size\":";
            json += String(static_cast<uint32_t>(entry.size()));
            json += ",\"packets\":";
            json += String(hasHeader ? header.packet_count : 0U);
            json += ",\"bounds_x\":";
            json += String(hasHeader ? header.bounds_x : 0U);
            json += ",\"bounds_y\":";
            json += String(hasHeader ? header.bounds_y : 0U);
            json += "}";
        }
        entry = dir.openNextFile();
    }
    json += "]";
    return json;
}

bool OfflineGallery::deleteFile(const char* rawName) const {
    if (!mounted || fileMutex == nullptr ||
        gMachine.systemState.load(std::memory_order_acquire) != PLOTTER_STATE_IDLE) {
        return false;
    }
    String fullPath;
    if (!resolveSafeFilePath(rawName, fullPath)) {
        return false;
    }
    if (xSemaphoreTake(fileMutex, pdMS_TO_TICKS(50)) != pdTRUE) {
        return false;
    }
    const bool removed = LittleFS.remove(fullPath);
    xSemaphoreGive(fileMutex);
    return removed;
}

bool OfflineGallery::startOfflineJob(const char* rawName) {
    if (!mounted || fileMutex == nullptr ||
        gMachine.systemState.load(std::memory_order_acquire) != PLOTTER_STATE_IDLE) {
        return false;
    }
    String fullPath;
    if (!resolveSafeFilePath(rawName, fullPath)) {
        return false;
    }
    if (xSemaphoreTake(fileMutex, pdMS_TO_TICKS(50)) != pdTRUE) {
        return false;
    }

    File file = LittleFS.open(fullPath, "r");
    PlotterFileHeader header{};
    if (!readHeaderFromFile(file, header)) {
        file.close();
        xSemaphoreGive(fileMutex);
        return false;
    }

    const PlotterConfigPayload cfg = gMachine.copyConfig();
    if (header.bounds_x > cfg.max_travel_x || header.bounds_y > cfg.max_travel_y) {
        file.close();
        gMachine.activeError.store(PLOTTER_ERR_SOFT_LIMIT_EXCEEDED, std::memory_order_release);
        xSemaphoreGive(fileMutex);
        return false;
    }

    if (!gMachine.requestQueueFlushAndWait(50U)) {
        file.close();
        xSemaphoreGive(fileMutex);
        return false;
    }

    if (activeFile) {
        activeFile.close();
    }
    activeFile = file;
    totalPackets.store(header.packet_count, std::memory_order_release);
    queuedPackets.store(0U, std::memory_order_release);
    gMachine.lastCompletedSeqId.store(0U, std::memory_order_release);
    gMachine.activeError.store(PLOTTER_ERR_NONE, std::memory_order_release);
    gMachine.isDryRunActive.store(false, std::memory_order_release);
    gMachine.isOfflineJobActive.store(true, std::memory_order_release);
    gMachine.systemState.store(PLOTTER_STATE_STREAMING, std::memory_order_release);
    xSemaphoreGive(fileMutex);
    return true;
}

void OfflineGallery::stopOfflineJobLocked() {
    if (activeFile) {
        activeFile.close();
    }
    totalPackets.store(0U, std::memory_order_release);
    queuedPackets.store(0U, std::memory_order_release);
    gMachine.isOfflineJobActive.store(false, std::memory_order_release);
}

void OfflineGallery::stopOfflineJob() {
    if (fileMutex == nullptr) {
        stopOfflineJobLocked();
        return;
    }
    if (xSemaphoreTake(fileMutex, pdMS_TO_TICKS(50)) == pdTRUE) {
        stopOfflineJobLocked();
        xSemaphoreGive(fileMutex);
    } else {
        gMachine.isOfflineJobActive.store(false, std::memory_order_release);
    }
}

void OfflineGallery::tickFeeder() {
    if (fileMutex == nullptr || xSemaphoreTake(fileMutex, pdMS_TO_TICKS(10)) != pdTRUE) {
        return;
    }
    struct MutexGuard {
        SemaphoreHandle_t handle;
        ~MutexGuard() { xSemaphoreGive(handle); }
    } lock{fileMutex};

    if (!gMachine.isOfflineJobActive.load(std::memory_order_acquire)) {
        if (activeFile) {
            activeFile.close();
        }
        return;
    }

    const uint8_t state = gMachine.systemState.load(std::memory_order_acquire);
    if (state == PLOTTER_STATE_ESTOP_LATCH || state == PLOTTER_STATE_IDLE) {
        stopOfflineJobLocked();
        return;
    }
    if (state != PLOTTER_STATE_STREAMING) {
        return;
    }
    if (!activeFile) {
        if (gMachine.motionQueue.isEmpty() &&
            !gMachine.isExecutingBlock.load(std::memory_order_acquire) &&
            gMachine.activeStepDelayUs.load(std::memory_order_acquire) == 0U) {
            stopOfflineJobLocked();
            gMachine.systemState.store(PLOTTER_STATE_IDLE, std::memory_order_release);
        }
        return;
    }

    while (gMachine.motionQueue.freeSlotCount() > 4U && activeFile.available() >= PLOTTER_FRAME_OVERHEAD) {
        uint8_t frameBuf[PLOTTER_MAX_FRAME_SIZE]{};
        if (activeFile.read(frameBuf, PLOTTER_FRAME_HEADER_SIZE) != PLOTTER_FRAME_HEADER_SIZE) {
            gMachine.activeError.store(PLOTTER_ERR_INVALID_FRAME, std::memory_order_release);
            stopOfflineJobLocked();
            gMachine.pauseRequested.store(true, std::memory_order_release);
            return;
        }

        const uint8_t payloadLen = frameBuf[3];
        if (payloadLen > PLOTTER_MAX_PAYLOAD_SIZE) {
            gMachine.activeError.store(PLOTTER_ERR_INVALID_FRAME, std::memory_order_release);
            stopOfflineJobLocked();
            gMachine.pauseRequested.store(true, std::memory_order_release);
            return;
        }

        const size_t remainingBytes = static_cast<size_t>(payloadLen) + PLOTTER_FRAME_CRC_SIZE;
        if (activeFile.read(frameBuf + PLOTTER_FRAME_HEADER_SIZE, remainingBytes) != remainingBytes) {
            gMachine.activeError.store(PLOTTER_ERR_INVALID_FRAME, std::memory_order_release);
            stopOfflineJobLocked();
            gMachine.pauseRequested.store(true, std::memory_order_release);
            return;
        }

        PlotterFrameView view{};
        const PlotterErrorCode validation = plotter_validate_frame(
            frameBuf,
            PLOTTER_FRAME_HEADER_SIZE + remainingBytes,
            PLOTTER_MAGIC_DOWNSTREAM,
            &view
        );
        if (validation != PLOTTER_ERR_NONE) {
            gMachine.activeError.store(validation, std::memory_order_release);
            stopOfflineJobLocked();
            gMachine.pauseRequested.store(true, std::memory_order_release);
            return;
        }

        if (view.msg_type == PLOTTER_MSG_MOTION) {
            PlotterMotionPayload motion{};
            if (plotter_read_payload(&view, &motion, sizeof(motion))) {
                MotionBlock block{};
                block.seqId = motion.seq_id;
                block.cmd = motion.cmd;
                block.flags = motion.flags;
                block.targetX = motion.target_x;
                block.targetY = motion.target_y;
                block.targetZ = motion.target_z;
                block.stepDelayUs = motion.step_delay_us;
                if (gMachine.motionQueue.tryPush(block)) {
                    queuedPackets.fetch_add(1U, std::memory_order_release);
                }
            }
        }
    }

    if (activeFile && activeFile.available() < PLOTTER_FRAME_OVERHEAD) {
        activeFile.close();
    }
}

uint32_t OfflineGallery::activeJobTotalPackets() const {
    return totalPackets.load(std::memory_order_acquire);
}

uint32_t OfflineGallery::activeJobQueuedPackets() const {
    return queuedPackets.load(std::memory_order_acquire);
}

}