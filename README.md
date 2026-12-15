<div align="center">

# BezelPress

**iOS-Style Elastic Hardware Button Bezel Indentation for Android**

[![Version](https://img.shields.io/badge/Version-v2.0.0_(Final)-00E5FF?style=for-the-badge&logo=github&logoColor=white)](../../releases/latest)
[![Android](https://img.shields.io/badge/Android-12_–_17-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://source.android.com)
[![LSPosed](https://img.shields.io/badge/LSPosed_%2F_Vector-Module-818CF8?style=for-the-badge)](https://github.com/LSPosed/LSPosed)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack_Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)

> **Verified on OriginOS (vivo & iQOO)** | Compatibility with other ROMs is untested.  
> *Tested on iQOO Neo9 running Android 17 / OriginOS 7 with KernelSU + Vector.*

</div>

---

## Overview

**BezelPress** is an LSPosed / Xposed module that brings tactile, elastic screen-edge feedback to Android whenever you press your physical **Volume Up**, **Volume Down**, or **Power** buttons.

When a hardware button is pressed, the display bezel smoothly curves inward with a pure AMOLED-black (`#000000`) indentation driven by spring physics—creating the optical illusion that the physical frame of your phone is flexing into the screen. Starting in **v2.0.0**, BezelPress also includes a customizable **Outline & Feathered Glow** engine so the indentation remains sharp, stylish, and clearly visible even in dark mode or on pure black wallpapers.

---

## Key Features

### Elastic Spring Physics
- Powered by `androidx.dynamicanimation` (`SpringAnimation` & `SpringForce`) for natural, organic compression on key press and fluid rebound on key release.
- Adjustable **Spring Speed** (`0.50x` to `2.00x`) so you can dial in anything from a snappy click to a heavy, viscous flex.
- Independent spring instances for **Volume Up**, **Volume Down**, and **Power**—pressing multiple buttons in rapid succession animates each indentation independently without interrupting the others.

### Outline & Feathered Glow (Dark Mode Ready)
- Pure black indentations naturally blend into dark themes. BezelPress solves this with a multi-pass **Rim Outline & Outer Glow** renderer:
  - **10 Built-in Color Presets:** Cyan (`#00E5FF`), White (`#FFFFFF`), Ice Blue (`#7DD3FC`), Neon Green (`#39FF14`), Gold (`#FFD54F`), Coral (`#FF6B6B`), Magenta (`#FF2D95`), Violet (`#A855F7`), Silver (`#CBD5E1`), and Stealth Gray (`#64748B`).
  - **Custom HSV Color Picker:** Expandable **Hue**, **Saturation**, and **Brightness** sliders with live `#HEX` readout for unlimited accent matching.
  - **Outline Thickness (`0.5 – 6.0 dp`):** From a subtle hairline edge to a bold accent border.
  - **Outline Opacity (`10% – 100%`):** Fine-tune intensity to match your display brightness.
  - **Feathering / Glow Radius (`0.0 – 18.0 dp`):** Hardware-accelerated `BlurMaskFilter` halo that softly blooms light outward into the screen while keeping the interior of the bulge pure `#000000`.

### Precision Hardware Calibration
- **Left or Right Edge:** Works whether your buttons are on the right side, left side, or split across edges.
- **Per-Button Y-Position Alignment (`5% – 95%`):** Align each bulge down to the millimeter with your device's physical button placement (pre-calibrated out of the box for the iQOO Neo9).
- **Shape Controls:** Customize **Bulge Depth** (`4 – 28 dp`) and **Vertical Spread** (`40 – 160 dp`).
- **Micro-Haptic Tick:** Optional subtle `CLOCK_TICK` tactile feedback triggered immediately on key press.

### Material 3 Companion App & Instant Live Sync
- **Interactive Miniature Phone Preview:** Test animations directly inside the app using press-and-hold buttons (**Test Vol+**, **Test Vol-**, **Test Power**).
- **Dark / Light Screen Preview Toggle:** Switch the preview display between Dark (`#050608`) and Light (`#F8FAFC`) backgrounds to verify how your outline and glow look in both themes.
- **Zero-Reboot Live Sync:** Tapping **Apply & Sync Now** writes settings to `MODE_WORLD_READABLE` preferences and broadcasts an instant foreground reload intent directly to `SystemUI`.

### System-Wide & Orientation Aware
- Renders over the **lockscreen**, **notification shade**, **status bar**, and **fullscreen apps/games**.
- Automatically adapts canvas coordinates across `0°`, `90°`, `180°`, and `270°` screen rotations so the bulge always stays anchored to the physical hardware buttons even in landscape mode.

---

## How It Works (Under the Hood)

BezelPress splits its workload cleanly between two system processes so input latency stays zero and rendering runs at your display's full refresh rate (120Hz / 144Hz):

    [ Physical Key Press (Vol+ / Vol- / Power) ]
                         │
                         ▼
    ┌──────────────────────────────────────────────────────────┐
    │  1. system_server (android) — PhoneWindowManagerHook     │
    │  • Hooks interceptKeyBeforeQueueing (AOSP + vivo/OEM)    │
    │  • Deduplicates chained callbacks within a 15ms window   │
    │  • Dispatches off-thread via dedicated HandlerThread     │
    │  • Clears Binder identity & broadcasts ACTION_HW_KEY     │
    └────────────────────┬─────────────────────────────────────┘
                         │  Foreground Broadcast IPC
                         ▼
    ┌──────────────────────────────────────────────────────────┐
    │  2. com.android.systemui — SystemUiHook                  │
    │  • Hooks Instrumentation.callApplicationOnCreate         │
    │  • Creates display-bound visual WindowContext (API 34+)  │
    │  • Attaches non-touchable trusted system overlay window  │
    └────────────────────┬─────────────────────────────────────┘
                         │
                         ▼
    ┌──────────────────────────────────────────────────────────┐
    │  3. Hardware-Accelerated 3-Pass Canvas Render            │
    │  • Pass 1: Outer feathered BlurMaskFilter glow halo      │
    │  • Pass 2: Pure #000000 AMOLED cubic-Bezier bulge fill   │
    │  • Pass 3: Crisp inner accent rim stroke on top          │
    └──────────────────────────────────────────────────────────┘

### Technical Highlights
1. **Non-Blocking Key Interception (`PhoneWindowManagerHook.kt`):**
   Hooks `interceptKeyBeforeQueueing` across `InputManagerService`, `InputManagerCallback`, `PhoneWindowManager`, and OEM subclasses (`VivoPhoneWindowManager`, `VivoPolicyImpl`, `VivoInterceptKeyRegister`). A 15ms event-time deduplicator ensures chained framework calls only fire once per physical press, while `Binder.clearCallingIdentity()` guarantees reliable broadcast delivery on Android 15–17.
2. **Android 14–17 Visual `WindowContext` Overlay (`SystemUiHook.kt`):**
   Modern Android versions restrict attaching system overlay windows from non-visual `Application` contexts. `SystemUiHook` creates a display-bound `WindowContext` paired with `TYPE_SECURE_SYSTEM_OVERLAY` / `TYPE_DISPLAY_OVERLAY` and `PRIVATE_FLAG_TRUSTED_OVERLAY`, ensuring visibility everywhere without intercepting touches (`FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE`).
3. **Zero-Allocation 120Hz+ Rendering (`BezelBulgeOverlayView.kt`):**
   When idle, `onDraw` exits immediately with zero GPU overhead. During animation, `BlurMaskFilter` instances and `Path` objects are cached and reused across frames, and `canvas.clipRect` keeps outer glow strictly inside display bounds.

---

## Configuration Reference

| Parameter | Range | Default | Description |
| :--- | :--- | :--- | :--- |
| **Enable Bezel Bulge** | `On / Off` | `On` | Master toggle for system-wide hardware key animations |
| **Hardware Button Edge** | `Right / Left` | `Right` | Screen edge where physical buttons are located |
| **Volume Up Y-Position** | `5% – 95%` | `29%` | Vertical center of the Volume Up indentation |
| **Volume Down Y-Position** | `5% – 95%` | `38%` | Vertical center of the Volume Down indentation |
| **Power Button Y-Position** | `5% – 95%` | `49%` | Vertical center of the Power button indentation |
| **Bulge Depth (Width)** | `4 – 28 dp` | `13 dp` | How far inward the black indentation flexes |
| **Bulge Spread (Height)** | `40 – 160 dp` | `96 dp` | Vertical span of the cubic-Bezier curve |
| **Spring Speed** | `0.50x – 2.00x` | `1.00x` | Stiffness multiplier for press/release spring physics |
| **Enable Rim Outline** | `On / Off` | `On` | Draws the accent outline & feathered glow along the bulge |
| **Outline Color** | `10 Presets + HSV` | `#00E5FF` | Accent color for the rim line and outer glow |
| **Outline Thickness** | `0.5 – 6.0 dp` | `1.6 dp` | Stroke width of the inner rim contour |
| **Outline Opacity** | `10% – 100%` | `78%` | Alpha transparency of the outline and glow |
| **Feathering / Glow** | `0.0 – 18.0 dp` | `6.0 dp` | Outer blur radius (`0.0 dp` = crisp line without halo) |
| **Micro-Haptic Tick** | `On / Off` | `Off` | Subtle vibration tick when pressing a hardware key |

---

## Installation & Setup

### Prerequisites
- Rooted Android device running **Android 12 – 17** (SDK 31–36)
- **LSPosed** or a modern fork such as **Vector** (via KernelSU / Magisk / APatch)

### Steps
1. Download `BezelPress-v2.0.0.apk` from the [**Releases**](../../releases/latest) page and install it.
2. Open your **LSPosed / Vector Manager** and go to the **Modules** tab.
3. Enable **BezelPress**.
4. In the module scope list, make sure **both** targets are checked:
   - **System Framework** (`android`)
   - **System UI** (`com.android.systemui`)
5. **Reboot your device** once so `SystemUI` and `system_server` load the hooks.
6. Open the **BezelPress** app, confirm the **"LSPosed Module Active"** banner is green, align the sliders with your physical buttons, customize your outline/glow, and tap **Apply & Sync Now**.

---

## FAQ & Notes

- **Why doesn't the built-in screen recorder capture the bulge?**  
  Because BezelPress attaches as a trusted system overlay (`TYPE_SECURE_SYSTEM_OVERLAY`) so it can render above the lockscreen and secure windows, Android's native screen recorder excludes that window layer by design.
- **Does it work on non-vivo/iQOO devices?**  
  Yes, the hook architecture targets standard AOSP `InputManagerService` and `PhoneWindowManager` classes first, with OEM vivo classes acting only as optional fallbacks. However, real-world testing has only been performed on **OriginOS (vivo / iQOO)**.
- **Will there be future updates?**  
  **No — `v2.0.0` is the final release of BezelPress.** The project is feature-complete and no further updates are planned.
