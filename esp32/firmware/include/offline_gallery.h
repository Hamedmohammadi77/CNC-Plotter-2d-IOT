#pragma once
#include <plotter_protocol.h>

#include <Arduino.h>
#include <FS.h>
#include <atomic>
#include <cstdint>
#include <freertos/FreeRTOS.h>
#include <freertos/semphr.h>

namespace plotter {

class OfflineGallery {
public:
    bool initialize();
    bool isMounted() const;
    uint32_t freeBytes() const;

    bool resolveSafeFilePath(const char* rawName, String& outPath) const;
    String buildFileListJson() const;
    bool deleteFile(const char* rawName) const;

    bool startOfflineJob(const char* rawName);
    void stopOfflineJob();
    void tickFeeder();

    uint32_t activeJobTotalPackets() const;
    uint32_t activeJobQueuedPackets() const;

private:
    bool readHeaderFromFile(File& file, PlotterFileHeader& outHeader) const;
    String extractBaseName(const char* path) const;
    void stopOfflineJobLocked();

    bool mounted = false;
    SemaphoreHandle_t fileMutex = nullptr;
    File activeFile;
    std::atomic<uint32_t> totalPackets{0U};
    std::atomic<uint32_t> queuedPackets{0U};
};

extern OfflineGallery gOfflineGallery;

}