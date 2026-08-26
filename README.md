# SkyBridge

Custom Android app for the **Skydroid H12 Pro** controller with deep integration for the **Pixhawk 6C** flight controller and **SIYI A8 Mini** gimbal camera.

Built by **Omega-Stratagem**.

## Features

### Controller (Skydroid H12 Pro)
- Full channel configuration (12 channels — min/mid/max/reverse/OOC)
- Profile presets (T12 Default, Left Hand, Right Hand Throttle)
- USB serial connection (same CP2102 protocol as stock app)
- Bluetooth connection support

### Pixhawk 6C Integration
- **Auto-detect** — heartbeat detection on connect
- **Stream rate presets** — Light / Normal / Heavy (one tap configures all MAVLink streams)
- **Live flight data** — attitude (roll/pitch/yaw), altitude, battery, GPS, speed, climb rate
- **Flight mode quick-switch** — Manual, Auto, Loiter, RTL, Guided
- **Arm/Disarm** from the app
- **Status text** display from the autopilot
- MAVLink v2 parser (self-contained — no external MAVLink dependency)

### SIYI A8 Mini Integration
- **Auto-detect** gimbal on UART
- **Gimbal control** — pitch/yaw sliders, center button, calibration
- **Zoom** — 1x to 30x slider
- **Photo capture** + **video recording** toggle
- **Thermal palette** selector (White Hot, Black Hot, Iron, Rainbow, etc.)
- **PIP mode** (Picture-in-Picture) selector
- **Camera switch** — EO ↔ IR
- SIYI protocol implementation (self-contained)

### PC Bridge
- **UDP broadcast** — forward MAVLink to QGroundControl (port 14550)
- **TCP server** — accept Mission Planner connections (port 5760)
- **Multi-port routing** — MAVLink, camera, raw serial on separate ports
- **Stream filters** — selectively forward only what you need
- Runs as a **foreground service** — survives backgrounding

## Architecture

```
SkyBridge/
├── comm/
│   ├── usb/          — USB serial manager (CP2102 CDC ACM)
│   ├── mavlink/      — MAVLink v2 parser + builder + flight data processor
│   ├── siyi/         — SIYI A8 Mini protocol (gimbal + camera control)
│   ├── bridge/       — PC bridge service (UDP + TCP)
│   ├── ConnectionManager.kt  — central link orchestrator
│   ├── LinkTypes.kt          — shared types
│   └── SkydroidProtocol.kt   — stock Skydroid frame protocol
├── model/
│   └── ChannelConfig.kt     — channel/profile data models
├── ui/
│   ├── MainActivity.kt       — dashboard with connection status
│   ├── channel/              — 12-channel configuration editor
│   ├── pixhawk/              — Pixhawk control panel
│   ├── camera/               — SIYI A8 Mini camera control
│   └── bridge/               — PC bridge configuration
└── res/
    ├── layout/               — all XML layouts (dark theme)
    └── values/               — styles
```

## Building

```bash
cd skybridge
./gradlew assembleDebug
```

Or open in Android Studio and build the `app` module.

## Installation

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Or copy the APK to the H12 Pro and install.

## Connection Setup

### Pixhawk 6C
1. Connect Pixhawk TELEM1 to the H12 Pro air unit's first UART/Ethernet port
2. Set Pixhawk SERIAL1_PROTOCOL to 2 (MAVLink 2)
3. Set SERIAL1_BAUD to 57 (57600 baud)
4. Open SkyBridge → Pixhawk tab → Apply "Normal" stream preset

### SIYI A8 Mini
1. Connect SIYI A8 Mini UART to the air unit's second UART/Ethernet port
2. Set SIYI baud rate to 115200
3. Open SkyBridge → Camera tab — gimbal and camera controls appear

### PC Bridge
1. Enable WiFi hotspot on the H12 Pro, or connect via USB tethering
2. Open SkyBridge → PC Bridge tab
3. Enter your PC's IP address (or leave blank for broadcast)
4. Tap "Start Bridge"
5. On PC: Open QGroundControl (auto-detects UDP 14550) or Mission Planner (TCP 5760)
