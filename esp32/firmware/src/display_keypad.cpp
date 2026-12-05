#include "display_keypad.h"
#include "auth_session.h"
#include "board_config.h"
#include "machine_state.h"
#include "motion_engine.h"
#include "offline_gallery.h"
#include "stepper_driver.h"
#include "wifi_manager.h"
#include <cstdio>

#if PLOTTER_ENABLE_TFT_HUD
#include <Adafruit_GFX.h>
#include <Adafruit_ST7735.h>
#include <SPI.h>
#include <qrcode.h>
#endif

namespace plotter
{

    namespace
    {

        struct KeypadAdcRange
        {
            uint16_t minValue;
            uint16_t maxValue;
            char keyChar;
        };

        constexpr KeypadAdcRange KEYPAD_RANGES[] = {
            {3700, 4095, ' '},
            {100, 250, '1'},
            {251, 450, '2'},
            {451, 650, '3'},
            {651, 850, 'A'},
            {851, 1050, '4'},
            {1051, 1250, '5'},
            {1251, 1450, '6'},
            {1451, 1650, 'B'},
            {1651, 1850, '7'},
            {1851, 2050, '8'},
            {2051, 2250, '9'},
            {2251, 2450, 'C'},
            {2451, 2650, '*'},
            {2651, 2850, '0'},
            {2851, 3050, '#'},
            {3051, 3350, 'D'}};

#if PLOTTER_ENABLE_TFT_HUD
        SPIClass gTftSpi(FSPI);
        Adafruit_ST7735 gTftDisplay(&gTftSpi, TFT_PIN_CS, TFT_PIN_DC, TFT_PIN_RST);

        const char *stateDisplayLabel(uint8_t state, uint16_t &outColor)
        {
            if (state == PLOTTER_STATE_STREAMING)
            {
                outColor = ST77XX_GREEN;
                return "PLOTTING";
            }
            if (state == PLOTTER_STATE_HOLD_PAUSED)
            {
                outColor = ST77XX_YELLOW;
                return "PAUSED";
            }
            if (state == PLOTTER_STATE_HOMING)
            {
                outColor = ST77XX_CYAN;
                return "HOMING";
            }
            if (state == PLOTTER_STATE_ESTOP_LATCH)
            {
                outColor = ST77XX_RED;
                return "E-STOP";
            }
            if (state == PLOTTER_STATE_ERROR)
            {
                outColor = ST77XX_RED;
                return "ERROR";
            }
            outColor = ST77XX_WHITE;
            return "IDLE";
        }

        void drawPairingQrCode(const char *payload)
        {
            QRCode qr{};
            uint8_t qrBuffer[160]{};
            qrcode_initText(&qr, qrBuffer, 4, ECC_LOW, payload);

            gTftDisplay.fillScreen(ST77XX_WHITE);
            const int16_t modulePx = 3;
            const int16_t totalPx = static_cast<int16_t>(qr.size) * modulePx;
            const int16_t offsetX = (128 - totalPx) / 2;
            const int16_t offsetY = (140 - totalPx) / 2;

            for (uint8_t y = 0U; y < qr.size; ++y)
            {
                for (uint8_t x = 0U; x < qr.size; ++x)
                {
                    if (qrcode_getModule(&qr, x, y))
                    {
                        gTftDisplay.fillRect(offsetX + x * modulePx, offsetY + y * modulePx, modulePx, modulePx, ST77XX_BLACK);
                    }
                }
            }

            gTftDisplay.setTextSize(1);
            gTftDisplay.setTextColor(ST77XX_BLACK, ST77XX_WHITE);
            gTftDisplay.setCursor(8, 146);
            gTftDisplay.print("SCAN TO PAIR");
        }

        void drawTelemetryHud()
        {
            const PlotterTelemetryPayload snap =
                gMachine.buildTelemetrySnapshot(gStepperDriver.activeCoilMask());
            const String ipStr = gWifiManager.activeIpString();

            gTftDisplay.setTextSize(1);
            gTftDisplay.setTextColor(ST77XX_GREEN, ST77XX_BLACK);
            gTftDisplay.setCursor(4, 6);
            gTftDisplay.printf("IP:%-15s", ipStr.c_str());

            gTftDisplay.drawRect(2, 20, 124, 56, ST77XX_WHITE);
            gTftDisplay.setTextColor(ST77XX_CYAN, ST77XX_BLACK);
            gTftDisplay.setCursor(8, 28);
            gTftDisplay.printf("X:%7.2f mm", snap.current_x / 100.0f);
            gTftDisplay.setCursor(8, 43);
            gTftDisplay.printf("Y:%7.2f mm", snap.current_y / 100.0f);
            gTftDisplay.setCursor(8, 58);
            gTftDisplay.printf("Z:%+6.2f mm", snap.current_z / 100.0f);

            gTftDisplay.setTextColor(ST77XX_YELLOW, ST77XX_BLACK);
            gTftDisplay.setCursor(4, 84);
            gTftDisplay.print("BUF");
            gTftDisplay.drawRect(28, 82, 96, 12, ST77XX_WHITE);
            const uint8_t usedSlots = PLOTTER_RING_BUFFER_CAPACITY - snap.free_slots;
            const uint8_t fillWidth = static_cast<uint8_t>((usedSlots * 92U) / PLOTTER_RING_BUFFER_CAPACITY);
            gTftDisplay.fillRect(30, 84, fillWidth, 8, ST77XX_ORANGE);
            if (fillWidth < 92U)
            {
                gTftDisplay.fillRect(30 + fillWidth, 84, 92U - fillWidth, 8, ST77XX_BLACK);
            }

            uint16_t badgeColor = ST77XX_WHITE;
            const char *label = stateDisplayLabel(snap.state, badgeColor);
            gTftDisplay.fillRect(2, 102, 124, 22, (snap.state == PLOTTER_STATE_ESTOP_LATCH) ? ST77XX_RED : ST77XX_BLACK);
            gTftDisplay.setTextColor((snap.state == PLOTTER_STATE_ESTOP_LATCH) ? ST77XX_WHITE : badgeColor);
            gTftDisplay.setCursor(8, 109);
            gTftDisplay.printf("STATE: %-10s", label);

            gTftDisplay.setTextColor(ST77XX_WHITE, ST77XX_BLACK);
            gTftDisplay.setCursor(4, 134);
            if (gMachine.isOfflineJobActive.load(std::memory_order_acquire))
            {
                gTftDisplay.printf("PLT: %lu/%lu   ",
                                   static_cast<unsigned long>(gOfflineGallery.activeJobQueuedPackets()),
                                   static_cast<unsigned long>(gOfflineGallery.activeJobTotalPackets()));
            }
            else
            {
                gTftDisplay.printf("SEQ: %-10lu", static_cast<unsigned long>(snap.last_ack_seq));
            }
        }
#endif

    }

    DisplayKeypad gDisplayKeypad;

    void DisplayKeypad::initialize()
    {
        initializeDisplay();
        initializeKeypad();
    }

    void DisplayKeypad::initializeDisplay()
    {
#if PLOTTER_ENABLE_TFT_HUD
        gTftSpi.begin(TFT_PIN_SCK, -1, TFT_PIN_MOSI, TFT_PIN_CS);
        gTftDisplay.initR(INITR_BLACKTAB);
        gTftDisplay.setRotation(0);
        gTftDisplay.fillScreen(ST77XX_BLACK);
#endif
    }

    void DisplayKeypad::initializeKeypad()
    {
#if PLOTTER_ENABLE_KEYPAD
        analogReadResolution(12);
        pinMode(KEYPAD_ADC_PIN, INPUT);
#endif
    }

    void DisplayKeypad::tick()
    {
        const uint32_t nowMs = millis();
        pollKeypad(nowMs);
        refreshDisplay(nowMs);
    }

    char DisplayKeypad::decodeAdcKey(uint16_t rawAdc) const
    {
        for (const KeypadAdcRange &entry : KEYPAD_RANGES)
        {
            if (rawAdc >= entry.minValue && rawAdc <= entry.maxValue)
            {
                return entry.keyChar;
            }
        }
        return ' ';
    }

    void DisplayKeypad::pollKeypad(uint32_t nowMs)
    {
#if PLOTTER_ENABLE_KEYPAD
        if ((nowMs - lastKeypadPollMs) < KEYPAD_POLL_MS)
        {
            return;
        }
        lastKeypadPollMs = nowMs;

        const char sampledKey = decodeAdcKey(static_cast<uint16_t>(analogRead(KEYPAD_ADC_PIN)));
        if (sampledKey == '#')
        {
            gOfflineGallery.stopOfflineJob();
            gMotionEngine.triggerEmergencyStopImmediate();
            latchedKey = '#';
            candidateKey = '#';
            return;
        }

        if (sampledKey != candidateKey)
        {
            candidateKey = sampledKey;
            return;
        }

        if (sampledKey == ' ')
        {
            latchedKey = ' ';
            return;
        }

        if (sampledKey != latchedKey)
        {
            latchedKey = sampledKey;
            executeKeyAction(sampledKey);
        }
#else
        (void)nowMs;
#endif
    }

    void DisplayKeypad::executeKeyAction(char keyChar)
    {
        const uint8_t state = gMachine.systemState.load(std::memory_order_acquire);

        if (keyChar == '0')
        {
            gMachine.activeError.store(PLOTTER_ERR_NONE, std::memory_order_release);
            if (state == PLOTTER_STATE_ERROR || state == PLOTTER_STATE_ESTOP_LATCH)
            {
                gMachine.systemState.store(PLOTTER_STATE_IDLE, std::memory_order_release);
            }
            return;
        }

        if (state != PLOTTER_STATE_IDLE)
        {
            return;
        }

        if (keyChar == 'A')
        {
            gMachine.submitJogRequest({KEYPAD_JOG_STEPS, 0U, PLOTTER_AXIS_Y, false});
        }
        else if (keyChar == 'B')
        {
            gMachine.submitJogRequest({-KEYPAD_JOG_STEPS, 0U, PLOTTER_AXIS_Y, false});
        }
        else if (keyChar == 'C')
        {
            gMachine.submitJogRequest({-KEYPAD_JOG_STEPS, 0U, PLOTTER_AXIS_X, false});
        }
        else if (keyChar == 'D')
        {
            gMachine.submitJogRequest({KEYPAD_JOG_STEPS, 0U, PLOTTER_AXIS_X, false});
        }
        else if (keyChar == '*')
        {
            gMachine.zeroAxes(PLOTTER_ZERO_XY);
        }
        else if (keyChar == '1')
        {
            gMachine.submitImmediateTask(ImmediateMotionTask::PEN_UP, 0U);
        }
        else if (keyChar == '4')
        {
            gMachine.submitImmediateTask(ImmediateMotionTask::PEN_DOWN, 0U);
        }
        else if (keyChar == '2')
        {
            gMotionEngine.requestSafeReturnHome(false);
        }
    }

    void DisplayKeypad::refreshDisplay(uint32_t nowMs)
    {
#if PLOTTER_ENABLE_TFT_HUD
        if ((nowMs - lastHudRefreshMs) < HUD_REFRESH_MS)
        {
            return;
        }
        lastHudRefreshMs = nowMs;

        const bool shouldShowQr = gAuthSession.isAuthRequired() && !gAuthSession.isClientAuthorized();
        if (shouldShowQr)
        {
            char qrBuf[96]{};
            const String ipStr = gWifiManager.activeIpString();
            gAuthSession.formatPairingQrPayload(ipStr.c_str(), SERVER_LISTEN_PORT, qrBuf, sizeof(qrBuf));
            const String qrStr(qrBuf);
            if (!showingQrScreen || qrStr != lastQrPayload)
            {
                drawPairingQrCode(qrBuf);
                lastQrPayload = qrStr;
                showingQrScreen = true;
            }
            return;
        }

        if (showingQrScreen)
        {
            gTftDisplay.fillScreen(ST77XX_BLACK);
            showingQrScreen = false;
        }
        drawTelemetryHud();
#else
        (void)nowMs;
#endif
    }

}