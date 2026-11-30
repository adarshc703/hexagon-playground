# Hexagon Playground

Android Java starter for experimenting with local GGUF models on Snapdragon devices.

## Included
- Rounded dark native Java UI
- GGUF file picker/import list
- CPU, Adreno OpenCL and Hexagon HTP v73 mode selector (selection UI only)
- RAM/device dashboard
- GitHub Actions debug APK workflow

## Current limitations
This is a buildable UI scaffold, **not a completed LLM runtime**. llama.cpp JNI inference has not yet been integrated. The backend selector records the requested mode only; it does not prove that CPU/HTP/GPU inference is active. NPU/GPU utilization percentages are not reliably exposed to ordinary Android apps, so no fabricated percentages are shown.

HTP access from an Android app sandbox must be validated separately. Successful Termux FastRPC/HTP execution does not guarantee app-sandbox access.

## Build
Push to GitHub. The workflow builds a debug APK on pushes to main and on manual dispatch. Download the `HexagonPlayground-debug-apk` artifact from Actions.

Target: ARM64 Android devices, including Snapdragon 6 Gen 1 / Adreno 710 / Hexagon v73 as an experimental target.
