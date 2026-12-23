#include "offline_gallery.h"
#include "machine_state.h"
#include <LittleFS.h>
#include <cctype>
#include <cstring>
#include <plotter_protocol.h>

namespace plotter {

namespace {

constexpr const char* GALLERY_DIR = "/plt";

struct JsonValidator {
    const char* s;
    size_t len;
    size_t pos = 0U;

    void skipWs() {
        while (pos < len) {
            const char ch = s[pos];
            if (ch == ' ' || ch == '\t' || ch == '\n' || ch == '\r') {
                ++pos;
            } else {
                break;
            }
        }
    }

    static bool isHexDigit(char ch) {
        return (ch >= '0' && ch <= '9') || (ch >= 'a' && ch <= 'f') || (ch >= 'A' && ch <= 'F');
    }

    bool matchLiteral(const char* lit) {
        const size_t n = std::strlen(lit);
        if ((pos + n) > len || std::memcmp(s + pos, lit, n) != 0) {
            return false;
        }
        pos += n;
        return true;
    }

    bool parseString() {
        if (pos >= len || s[pos] != '"') return false;
        ++pos;
        while (pos < len) {
            const unsigned char ch = static_cast<unsigned char>(s[pos++]);
            if (ch == '"') return true;
            if (ch < 0x20U) return false;
            if (ch == '\\') {
                if (pos >= len) return false;
                const char esc = s[pos++];
                if (esc == 'u') {
                    if ((pos + 4U) > len) return false;
                    for (size_t i = 0U; i < 4U; ++i) {
                        if (!isHexDigit(s[pos + i])) return false;
                    }
                    pos += 4U;
                } else if (esc != '"' && esc != '\\' && esc != '/' &&
                           esc != 'b' && esc != 'f' && esc != 'n' &&
                           esc != 'r' && esc != 't') {
                    return false;
                }
            }
        }
        return false;
    }

    bool parseNumber() {
        if (pos < len && s[pos] == '-') ++pos;
        if (pos >= len) return false;
        if (s[pos] == '0') {
            ++pos;
        } else if (s[pos] >= '1' && s[pos] <= '9') {
            while (pos < len && s[pos] >= '0' && s[pos] <= '9') ++pos;
        } else {
            return false;
        }
        if (pos < len && s[pos] == '.') {
            ++pos;
            if (pos >= len || s[pos] < '0' || s[pos] > '9') return false;
            while (pos < len && s[pos] >= '0' && s[pos] <= '9') ++pos;
        }
        if (pos < len && (s[pos] == 'e' || s[pos] == 'E')) {
            ++pos;
            if (pos < len && (s[pos] == '+' || s[pos] == '-')) ++pos;
            if (pos >= len || s[pos] < '0' || s[pos] > '9') return false;
            while (pos < len && s[pos] >= '0' && s[pos] <= '9') ++pos;
        }
        return true;
    }

    bool parseArray(int depth) {
        if (depth > 16 || pos >= len || s[pos] != '[') return false;
        ++pos;
        skipWs();
        if (pos < len && s[pos] == ']') {
            ++pos;
            return true;
        }
        for (;;) {
            if (!parseValue(depth + 1)) return false;
            skipWs();
            if (pos >= len) return false;
            if (s[pos] == ',') {
                ++pos;
                skipWs();
                continue;
            }
            if (s[pos] == ']') {
                ++pos;
                return true;
            }
            return false;
        }
    }

    bool parseObject(int depth) {
        if (depth > 16 || pos >= len || s[pos] != '{') return false;
        ++pos;
        skipWs();
        if (pos < len && s[pos] == '}') {
            ++pos;
            return true;
        }
        for (;;) {
            skipWs();
            if (!parseString()) return false;
            skipWs();
            if (pos >= len || s[pos] != ':') return false;
            ++pos;
            if (!parseValue(depth + 1)) return false;
            skipWs();
            if (pos >= len) return false;
            if (s[pos] == ',') {
                ++pos;
                continue;
            }
            if (s[pos] == '}') {
                ++pos;
                return true;
            }
            return false;
        }
    }

    bool parseValue(int depth) {
        skipWs();
        if (pos >= len) return false;
        const char ch = s[pos];
        if (ch == '{') return parseObject(depth);
        if (ch == '[') return parseArray(depth);
        if (ch == '"') return parseString();
        if (ch == 't') return matchLiteral("true");
        if (ch == 'f') return matchLiteral("false");
        if (ch == 'n') return matchLiteral("null");
        if (ch == '-' || (ch >= '0' && ch <= '9')) return parseNumber();
        return false;
    }
};

bool isValidJsonObject(const char* data, size_t len) {
    if (data == nullptr || len < 2U) return false;
    JsonValidator v{data, len, 0U};
    v.skipWs();
    if (!v.parseObject(0)) return false;
    v.skipWs();
    return v.pos == v.len;
}

bool isAllowedFilenameChar(char ch) {
    return std::isalnum(static_cast<unsigned char>(ch)) || ch == '_' || ch == '-' || ch == '.';
}

bool endsWithIgnoreCase(const String& name, const char* suffix) {
    const size_t nLen = name.length();
    const size_t sLen = std::strlen(suffix);
    if (nLen < sLen) return false;
    for (size_t i = 0U; i < sLen; ++i) {
        if (std::tolower(static_cast<unsigned char>(name[nLen - sLen + i])) !=
            std::tolower(static_cast<unsigned char>(suffix[i]))) {
            return false;
        }
    }
    return true;
}

}

OfflineGallery gOfflineGallery;

bool OfflineGallery::initialize() {
    if (fileMutex == nullptr) {
        fileMutex = xSemaphoreCreateMutex();
    }
    mounted = LittleFS.begin(false);
    if (mounted) {
        if (!LittleFS.exists(GALLERY_DIR)) {
            LittleFS.mkdir(GALLERY_DIR);
        }
        LittleFS.remove(TEMP_UPLOAD_PATH);
        LittleFS.remove(TEMP_META_PATH);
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

bool OfflineGallery::lockFileAccess(uint32_t timeoutMs) const {
    if (fileMutex == nullptr) {
        return false;
    }
    return xSemaphoreTake(fileMutex, pdMS_TO_TICKS(timeoutMs)) == pdTRUE;
}

void OfflineGallery::unlockFileAccess() const {
    if (fileMutex != nullptr) {
        xSemaphoreGive(fileMutex);
    }
}

bool OfflineGallery::resolveSafeFilePath(const char* rawName, String& outPath) const {
    if (rawName == nullptr || rawName[0] == '\0' || rawName[0] == '_') {
        return false;
    }
    const size_t length = std::strlen(rawName);
    if (length < 5U || length > 30U) {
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

bool OfflineGallery::resolveSafeMetaPath(const char* rawPltName, String& outMetaPath) const {
    String pltPath;
    if (!resolveSafeFilePath(rawPltName, pltPath)) {
        return false;
    }
    outMetaPath = pltPath.substring(0, pltPath.length() - 4) + ".meta";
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
    return plotter_validate_file_header(&outHeader) == PLOTTER_ERR_NONE;
}

bool OfflineGallery::validatePltFile(const char* fullPath) const {
    File file = LittleFS.open(fullPath, "r");
    if (!file) {
        return false;
    }
    PlotterFileHeader header{};
    if (!readHeaderFromFile(file, header)) {
        file.close();
        return false;
    }

    uint32_t frameCount = 0U;
    uint8_t frameBuf[PLOTTER_MAX_FRAME_SIZE]{};
    while (file.available() > 0) {
        if (file.available() < static_cast<int>(PLOTTER_FRAME_OVERHEAD)) {
            file.close();
            return false;
        }
        if (file.read(frameBuf, PLOTTER_FRAME_HEADER_SIZE) != PLOTTER_FRAME_HEADER_SIZE) {
            file.close();
            return false;
        }
        const uint8_t payloadLen = frameBuf[3];
        if (payloadLen > PLOTTER_MAX_PAYLOAD_SIZE) {
            file.close();
            return false;
        }
        const size_t remaining = static_cast<size_t>(payloadLen) + PLOTTER_FRAME_CRC_SIZE;
        if (file.read(frameBuf + PLOTTER_FRAME_HEADER_SIZE, remaining) != remaining) {
            file.close();
            return false;
        }
        PlotterFrameView view{};
        if (plotter_validate_frame(frameBuf, PLOTTER_FRAME_HEADER_SIZE + remaining, PLOTTER_MAGIC_DOWNSTREAM, &view) != PLOTTER_ERR_NONE) {
            file.close();
            return false;
        }
        ++frameCount;
    }
    file.close();
    return frameCount == header.packet_count;
}

bool OfflineGallery::saveMetaJson(const char* rawPltName, const uint8_t* data, size_t len) const {
    if (!mounted || fileMutex == nullptr || data == nullptr || len == 0U || len > PLOTTER_FILE_META_MAX_BYTES) {
        return false;
    }
    String pltPath;
    String metaPath;
    if (!resolveSafeFilePath(rawPltName, pltPath) || !resolveSafeMetaPath(rawPltName, metaPath)) {
        return false;
    }

    size_t start = 0U;
    size_t end = len;
    while (start < end && std::isspace(static_cast<unsigned char>(data[start]))) ++start;
    while (end > start && std::isspace(static_cast<unsigned char>(data[end - 1U]))) --end;
    if (!isValidJsonObject(reinterpret_cast<const char*>(data), len)) {
        return false;
    }
    const size_t bodyLen = end - start;

    if (!lockFileAccess(50U)) {
        return false;
    }
    if (!LittleFS.exists(pltPath) || freeBytes() < bodyLen) {
        unlockFileAccess();
        return false;
    }

    File tmp = LittleFS.open(TEMP_META_PATH, "w");
    if (!tmp) {
        unlockFileAccess();
        return false;
    }
    const bool written = (tmp.write(data + start, bodyLen) == bodyLen);
    tmp.close();
    if (!written) {
        LittleFS.remove(TEMP_META_PATH);
        unlockFileAccess();
        return false;
    }
    bool renamed = LittleFS.rename(TEMP_META_PATH, metaPath);
    if (!renamed) {
        LittleFS.remove(metaPath);
        renamed = LittleFS.rename(TEMP_META_PATH, metaPath);
    }
    if (!renamed) {
        LittleFS.remove(TEMP_META_PATH);
    }
    unlockFileAccess();
    return renamed;
}

String OfflineGallery::readMetaJsonIfValid(const String& pltPath) const {
    const String metaPath = pltPath.substring(0, pltPath.length() - 4) + ".meta";
    if (!LittleFS.exists(metaPath)) {
        return String("null");
    }
    File f = LittleFS.open(metaPath, "r");
    if (!f || f.size() == 0U || f.size() > PLOTTER_FILE_META_MAX_BYTES) {
        if (f) f.close();
        return String("null");
    }
    String raw = f.readString();
    f.close();
    raw.trim();
    if (!isValidJsonObject(raw.c_str(), raw.length())) {
        return String("null");
    }
    return raw;
}

String OfflineGallery::buildFileListJson(bool includeMeta) const {
    if (!mounted || !lockFileAccess(100U)) {
        return String("[]");
    }
    File dir = LittleFS.open(GALLERY_DIR);
    if (!dir || !dir.isDirectory()) {
        if (dir) dir.close();
        unlockFileAccess();
        return String("[]");
    }

    String json = "[";
    bool first = true;
    File entry = dir.openNextFile();
    while (entry) {
        if (!entry.isDirectory()) {
            const String baseName = extractBaseName(entry.name());
            if (!baseName.startsWith("_") && endsWithIgnoreCase(baseName, ".plt")) {
                PlotterFileHeader header{};
                const bool hasHeader = readHeaderFromFile(entry, header);
                if (!first) {
                    json += ",";
                }
                first = false;
                json += "{\"name\":\"";
                json += baseName;
                json += "\",\"size\":";
                json += String(static_cast<uint32_t>(entry.size()));
                json += ",\"packets\":";
                json += String(hasHeader ? header.packet_count : 0U);
                json += ",\"bounds_x\":";
                json += String(hasHeader ? header.bounds_x : 0U);
                json += ",\"bounds_y\":";
                json += String(hasHeader ? header.bounds_y : 0U);
                if (includeMeta) {
                    json += ",\"meta\":";
                    json += readMetaJsonIfValid(String(GALLERY_DIR) + "/" + baseName);
                }
                json += "}";
            }
        }
        entry.close();
        entry = dir.openNextFile();
    }
    dir.close();
    unlockFileAccess();
    json += "]";
    return json;
}

bool OfflineGallery::deleteFile(const char* rawName) const {
    if (!mounted || fileMutex == nullptr ||
        gMachine.systemState.load(std::memory_order_acquire) != PLOTTER_STATE_IDLE) {
        return false;
    }
    String fullPath;
    String metaPath;
    if (!resolveSafeFilePath(rawName, fullPath) || !resolveSafeMetaPath(rawName, metaPath)) {
        return false;
    }
    if (!lockFileAccess(50U)) {
        return false;
    }
    const bool removed = LittleFS.remove(fullPath);
    if (LittleFS.exists(metaPath)) {
        LittleFS.remove(metaPath);
    }
    unlockFileAccess();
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
    if (!lockFileAccess(50U)) {
        return false;
    }

    File file = LittleFS.open(fullPath, "r");
    PlotterFileHeader header{};
    if (!readHeaderFromFile(file, header)) {
        file.close();
        unlockFileAccess();
        return false;
    }

    const PlotterConfigPayload cfg = gMachine.copyConfig();
    if (header.bounds_x > cfg.max_travel_x || header.bounds_y > cfg.max_travel_y) {
        file.close();
        gMachine.activeError.store(PLOTTER_ERR_SOFT_LIMIT_EXCEEDED, std::memory_order_release);
        unlockFileAccess();
        return false;
    }

    if (!gMachine.requestQueueFlushAndWait(50U)) {
        file.close();
        unlockFileAccess();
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
    unlockFileAccess();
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
    if (lockFileAccess(50U)) {
        stopOfflineJobLocked();
        unlockFileAccess();
    } else {
        gMachine.isOfflineJobActive.store(false, std::memory_order_release);
    }
}

void OfflineGallery::tickFeeder() {
    if (!lockFileAccess(10U)) {
        return;
    }
    struct MutexGuard {
        const OfflineGallery* self;
        ~MutexGuard() { self->unlockFileAccess(); }
    } lock{this};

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

    if (activeFile) {
        const int rem = activeFile.available();
        if (rem == 0) {
            activeFile.close();
        } else if (rem < static_cast<int>(PLOTTER_FRAME_OVERHEAD)) {
            gMachine.activeError.store(PLOTTER_ERR_INVALID_FRAME, std::memory_order_release);
            stopOfflineJobLocked();
            gMachine.pauseRequested.store(true, std::memory_order_release);
        }
    }
}

uint32_t OfflineGallery::activeJobTotalPackets() const {
    return totalPackets.load(std::memory_order_acquire);
}

uint32_t OfflineGallery::activeJobQueuedPackets() const {
    return queuedPackets.load(std::memory_order_acquire);
}

}
