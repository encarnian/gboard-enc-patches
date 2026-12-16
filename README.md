# Gboard Enhancement Patches Suite

<p align="center">
  <a href="https://morphe.software/add-source?github=encarnian/gboard-enc-patches"><img alt="Add to Morphe" src="https://img.shields.io/badge/Morphe-Add%20Source-00A8FF?style=for-the-badge"></a>
  <img alt="Gboard" src="https://img.shields.io/badge/Target-Gboard-4285F4?style=for-the-badge">
  <img alt="License" src="https://img.shields.io/badge/License-GPLv3-green?style=for-the-badge">
</p>

A standalone, Morphe/ReVanced-compatible bytecode and resource patch suite for **Gboard** (`com.google.android.inputmethod.latin`).

This repository provides three independent patches that can be selected individually or together in the **Morphe** app alongside other third-party patch sources:

1. **Backspace Repeat Haptic Feedback**: Introduces continuous tactile feedback pulses when the backspace key is held down during repeated character deletion (with empty text suppression and a dedicated settings toggle).
2. **Enter Key Tasker Event**: Broadcasts a high-priority Android Intent event to **Tasker** whenever the Enter key or bottom-right IME Action key is pressed, including active app package name, action type, raw keycode, and preceding text.
3. **Glide Trail Customization**: Samsung Keyboard / Good Lock (Keys Cafe) style glide typing trail customization. Allows customizing trail speed (fade duration), dynamic Rainbow RGB spectrum, solid custom color via an interactive HSV Color Wheel with presets, thickness, and length decay.

---

## 📱 Quick Setup: Use in Morphe App

1. **Add Repository Source**:
   - Open **Morphe** on your phone.
   - Go to **Settings** ⚙️ -> **Sources**.
   - Tap **Add Source** and enter:
     ```
     https://github.com/encarnian/gboard-enc-patches
     ```
   - Alternatively, tap the **Add to Morphe** button above from your Android browser.

2. **Patch Gboard**:
   - In Morphe, navigate to the **Patcher** tab.
   - Select **Gboard** (`18.8.3.1022711984-release-arm64-v8a`, `18.0.3.954559732-release-arm64-v8a`, or compatible).
   - In the patch selection list, you will see all available patches:
     - ☑️ **Backspace Repeat Haptic Feedback**
     - ☑️ **Enter Key Tasker Event**
     - ☑️ **Glide Trail Customization**
   - Select the patches you desire and tap **Patch**!
   - Install the generated APK.

---

## ⚡ Patch 1: Backspace Repeat Haptic Feedback

- **How it works:** Dynamically hooks Gboard's repeat key dispatch pipeline and native `PressEffectPlayer` (`PressEffectPlayerImpl.performBasicTapEffect`). While backspace is held down, every deletion step fires a native tactile pulse.
- **Haptic Style & Custom Strength:** Choose between **Match Gboard keypress**, **Light crisp tick** (text-handle click), **Subtle release**, or **Custom strength (1–100 ms)** with a live test-vibration button right in the dialog.
- **Repeat Interval Throttle:** Optionally set a minimum interval (0–150 ms) between repeat pulses so fast deletion stays crisp instead of blurring into a buzz.
- **Smart suppression:** Automatically suppresses vibration when the cursor is at the start of an empty field with no selection, while still vibrating in terminals, WebViews, and password fields where editors return `null` for cursor text.
- **Gboard Settings:** Adds toggle, style, and interval controls under *Settings -> Preferences -> Key tap*.

---

## ⚡ Patch 2: Enter Key Tasker Event

- **How it works:** Dynamically hooks Gboard's central input dispatch pipeline (`GoogleInputMethodService`). Whenever the bottom-right key is pressed—whether for a standard newline (keycode 66/160) or an IME action (Send, Search, Go, Done, Next)—an Intent broadcast is immediately dispatched with zero latency.
- **Gboard Settings:** Adds a toggle under *Settings -> Preferences -> Key tap* (*"Send Enter key to Tasker"*).

### Tasker Setup Guide

1. Open **Tasker** -> go to the **Profiles** tab.
2. Tap **+** -> select **Event** -> **System** -> **Intent Received**.
3. In the **Action** field, enter:
   ```
   dev.custom.gboard.ENTER_PRESSED
   ```
4. Leave Cat, Scheme, Mime, and Path blank. Tap the back button to save the event.
5. Link a new Task. Inside the Task, you can use the following local variables:

| Tasker Variable | Description | Example Values |
| :--- | :--- | :--- |
| `%package` | Package name of the active foreground app | `com.whatsapp`, `com.google.android.apps.messaging` |
| `%action_type` | Action triggered | `ENTER`, `SEND`, `SEARCH`, `GO`, `DONE`, `NEXT` |
| `%key_code` | Raw keycode integer | `66` (Enter), `160` (Numpad Enter), `-10018` (Action) |
| `%text_before` | Text before the cursor (up to 100 chars) | `"Order #12345"` |
| `%timestamp` | Epoch time in milliseconds | `1726831000000` |

#### Example Tasker Actions:
- Flash a notification: `Enter pressed in %package: %action_type`
- Conditional action: Only run when pressed in WhatsApp:
  ```
  If %package ~ com.whatsapp
  ```

---

## ⚡ Patch 3: Glide Trail Customization

Customizes Gboard's glide typing gesture trail with full visual control inspired by Samsung Keyboard's Keys Cafe:

- **How it works:** Dynamically hooks Gboard's `GestureOverlayView` and gesture path processor. Replaces the hardcoded 1000ms fade timer with a dynamically configurable decay clock and adjusts stroke width, opacity, point retention buffer, proportional tail taper decay, and paint color filter with zero-GC caching.
- **Interactive HSV Color Wheel + Hex Input:** Tap the color wheel setting to open a Light/Dark adaptive color picker featuring a live tapered trail preview, radial HSV wheel, tap-to-edit `#RRGGBB` hex input, brightness slider, 9 quick presets, and a "Reset to Theme" option. Picking a solid color automatically syncs the Rainbow RGB toggle off.
- **Dynamic Rainbow RGB Mode + Speed Control:** Continuously cycles through the HSV color spectrum with a dedicated cycle-speed slider (400ms turbo to 8000ms chill).
- **Continuous Control Sliders:**
  - **Opacity:** Slider from 10% (subtle) to 100% (solid) with live preview.
  - **Fade Duration (Speed):** Slider from 200ms (ultra-fast, snappy) to 4000ms (slow lingering ribbon).
  - **Width & Thickness:** Slider from 2dp (thin hairline) to 40dp (thick prominent glow) with live preview.
  - **Length & Retention:** Slider from 5 points (tight compact tail) to 100 points (extended full trail ribbon) with proportional smooth tail taper.
- **Grouped Settings:** All customization controls are cleanly grouped under a dedicated *"Glide Trail Customizations"* category directly beneath the stock "Glide trail" toggle in *Settings -> Glide typing*, and automatically enable/disable together.

---

## 🛠️ Building Locally

```bash
# Clone the repository
git clone https://github.com/encarnian/gboard-enc-patches.git
cd gboard-enc-patches

# Compile patches and generate release bundle (.mpp)
./build.sh
```

Compiled outputs will be located in `dist/`:
- `dist/patches-2.0.1.mpp`: Release bundle for Morphe Manager.
- `dist/gboard-backspace-haptics.jar`: Standard JAR format.

