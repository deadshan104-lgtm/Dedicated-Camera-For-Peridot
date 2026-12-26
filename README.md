# F6 Camera 3.0

A native Camera2 app for the POCO F6. The package is `in.f6.camera`, version code 4. This build uses the signing certificate from F6 Camera 1.0, 2.0 and 2.1. Install it over the previous build and select **Update**. Other camera apps can stay installed. Minimum Android 11 (API 30), target and compile SDK 35.

## Use a LUT or create your own look

1. Tap **LUT** above the zoom controls, or open **Settings → Color & LUTs**. In **Looks**, swipe through thumbnails of the current scene. Pick Amber, Teal & orange, Soft film, Chrome, Vivid, Noir, Dusk or Portrait. Choose **Original** to clear the color adjustments and return to direct capture.
2. To try the extra Cinema look, put `examples/F6-Cinema.cube` on the phone. Tap **Import .cube**, then choose the file in the Android file picker. The app stores a private copy. Find it again under **My LUTs**. Removing an import leaves the file you picked intact.
3. Set **Strength** from 0 to 100%. In **Adjust**, change contrast, saturation or warmth. Strength blends the whole result with the original. Hold **Hold original** to see the unfiltered preview. Release to see the edited result. Tap **Done**. The app remembers the chosen look across lenses, modes and restarts.
4. Tap **Export** to save the current settings as a standard 3D `.cube` file. The exported LUT includes all three adjustments and strength. To reuse it at the same strength, first choose Original, then import the exported file at 100%.
5. In **Tools**, turn on **Keep original JPEG** to save a second copy with the suffix `_Original` whenever a color look is active. This uses extra storage. RAW DNG files always contain the original sensor data.

### Preview guides

The luminance histogram runs from dark shades on the left to highlights on the right. It samples a small preview and scales the graph to bring out smaller peaks. Tap **Zebra highlights** to cycle through 95%, 100%, 90% and Off. The stripes show bright areas of the edited SDR preview. **Focus peaking** draws cyan on strong local edges. Use it as a guide when adjusting focus. These three aids stay out of the saved image or movie.

### Formats and limits

- Use creative LUTs made for SDR camera images. The app accepts a single 1D table with 2–65,536 entries or a single 3D table with 2–65 points per axis. Files may be up to 24 MiB. Standard domain bounds and input ranges are supported. Camera log conversion and combined 1D plus 3D files are outside this workflow.
- Color is applied to JPEGs, standard SDR H.264 and HEVC video, and Motion JPEG. HDR HLG10, constrained slow motion and explicitly chosen color spaces other than sRGB pause the look and guides. Switch to regular SDR and Default or sRGB to resume. Live LUT previews, zebras and peaking require Android 13 or later. On older supported phones, color changes apply at capture time.
- The same 8-bit lookup table feeds the photo, preview and video transforms. Camera processing and compression can change the appearance slightly. An edited JPEG is decoded and recompressed at the selected quality. The camera's EXIF orientation is retained. The Original setting bypasses the extra decode and encode.
- Filtered MP4 recording needs a recordable OpenGL ES 3 surface. Try 1080p first. On a rejected setup, use a smaller size or Original. At 4096 × 3072, grading each Motion JPEG frame can reduce the capture rate substantially. Keep the camera steady and check the actual rate in the timer before recording a long clip.

## Record 3072p video on the main camera

1. Choose **Video**, tap the top resolution button, then select **3072p 4:3** with **4096 × 3072** in the right column. The separate square option uses 3072 × 3072.
2. Select one of the available MP4 encoder and frame-rate combinations, or choose **Motion JPEG**. The camera and encoder are checked together. Lower supported rates can appear when 30 fps is unavailable.
3. If no MP4 encoder accepts this frame size, Motion JPEG uses a repeating Camera2 JPEG stream. The writer checks the actual JPEG dimensions and saves full-size frames with their own timestamps in a MOV file. It supports silent video and optional 48 kHz mono PCM audio. Tap the mic icon for audio.
4. Try a short clip first. The timer shows the measured average frame rate and approximate file size. Motion JPEG requires at least two full frames. Its capture rate depends on camera processing and storage speed. It can be substantially slower than 30 fps, and files may grow by hundreds of megabytes per minute. Change JPEG quality under **Recording** to control file size. Recording stops when the app detects less than 128 MiB free.
5. Tap the thumbnail for the built-in viewer. It decodes a reduced preview while preserving the original clip in DCIM/F6 Camera. External players need support for Motion JPEG in QuickTime MOV. For smoother video, select a compatible MP4 resolution.

## Take a picture

- Grant camera permission. Use the shutter or a volume key. Tap to meter or focus, pinch to zoom and swipe across the viewfinder to change modes.
- Tap the center resolution button for the full list of output sizes. Use the sliders icon at the top right for the options below. The app queries each camera when it opens and removes duplicate sizes.
- The preferred rear and front sizes from the supplied camera report are 4096 × 3072 and 2592 × 1944. The app falls back to similar resolutions when needed.
- The flash button offers Off, Auto, Always and Torch when supported. Video uses continuous light. The front camera in the supplied report has no flash or autofocus.
- Open **Capture** to set JPEG quality, the self-timer, a burst of 3, 5 or 10 JPEGs, or paired DNG and JPEG capture. Tap the format badge to toggle RAW on a supported lens. A DNG may show more of the scene than the zoomed JPEG.
- Tap the last-capture thumbnail to open the image or video. Files go to `DCIM/F6 Camera`.

## Exposure and color

- **Pro** shows ISO, shutter, manual focus, white balance and compensation sliders. **Exposure & focus → Pro sliders** can also display them in Photo and Video. The controls apply before recording.
- Setting ISO or shutter switches both to manual. The other value starts from the current meter reading. Tap Auto on either slider to restore automatic exposure. Video shutter time stays within one frame. Long still exposures use a faster preview.
- **Exposure & focus** includes AE lock, EV compensation, macro, single autofocus and continuous focus where supported. The reported −4 to +4 EV range uses 1/6 EV steps. Manual focus needs a positive focus-distance range from the selected lens.
- **White balance** offers automatic adjustment, AWB lock and the camera's presets. On devices with manual color correction, Temperature uses approximate gains from 2000 to 10000 K. The slider moves in 100 K steps after the presets.
- **Stabilization** offers automatic selection, Off, optical and video stabilization according to the lens. Auto favors electronic stabilization for video and optical for stills.
- **Image processing** exposes supported noise reduction, sharpening, hot pixel correction, lens shading, color fringing and tone mapping modes.

## Video

1. Open Video. Tap the microphone for audio and grant permission if prompted. Without this permission video is silent.
2. Tap the fps badge to choose a fixed or variable target range. The recorder uses the upper value as its target. The initial preference is 1080p at 30 fps. The camera and encoder must support the selected size and speed together.
3. Open **Recording** for H.264, HEVC, automatic or manual bitrate, and 10-bit HLG over HEVC when available. HLG needs a compatible camera profile and Main 10 encoder. It uses a separate preview surface, HEVC encoder, MP4 muxer and optional AAC audio track.
4. **Slow motion** lists high-speed size and rate pairs reported at runtime. It uses a constrained high-speed camera session, automatic controls and silent 30 fps playback. The original report did not include specific high-speed rates.
5. If video fails, start with 1920 × 1080, 30 fps, H.264, automatic bitrate and default preview size. Restore defaults through **Reset this mode**.

## Advanced controls

Choose **Advanced** to select a preview size, live metering, stream use cases or a compatible color space. Match the preview and capture aspect ratios for close framing. Use cases label preview, still and recording outputs for the camera driver. In Photo and Pro, supported YUV or private reprocessing captures an intermediate frame and sends it through the camera's image processor for JPEG output. This is a single-shot mode. It switches off paired RAW and burst.

The app remembers settings for each lens and mode while open. Size, RAW preference, grid, sound and the last-capture URI persist locally. A rejected stream combination can cause an automatic return to standard settings. Only camera and microphone permissions are declared. The app has no network permission or background capture service.

## Build from source

Use a JDK 17 or 21, Bash, Python 3, the Android SDK platform 35 and Build Tools 35.0.0. No Gradle or external app dependencies are needed. The host video tests use FFmpeg and ffprobe. Run the commands in this folder. The example generates a new key for personal builds. Keep that key and password private and reuse them for your own updates. Android requires the same signing certificate for updates to an installed package.

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export KEYSTORE="$HOME/f6-local.p12"
read -rsp 'Enter your signing password ' KS_PASS
export KS_PASS
keytool -genkeypair -alias f6 -keystore "$KEYSTORE" -storetype PKCS12 \
  -keyalg RSA -keysize 3072 -validity 10000 -storepass:env KS_PASS \
  -dname "CN=F6 Camera"
bash build.sh
unset KS_PASS
bash tests/test.sh
```

The signed output goes to `build/F6-Camera.apk`. Set `SDK_TOOLS` or `ANDROID_JAR` for custom SDK locations. Signing credentials and SDK files are excluded from the source archive.

## Verification

The supplied tests cover the reported stream lists for Xiaomi 24069RA21C, all listed AE target ranges, sensor rotation, metering, control state, capture sequencing, session selection, failure recovery, media storage and package integrity. The two reported lists contain 28 unique rear sizes and 20 unique front sizes. Missing characteristics, including specific high-speed pairs, encoder capabilities and sensor ranges, use synthetic values in tests only. Test fixtures are excluded from the app.

The 3072p regression tests simulate an encoder rejecting all full-resolution rates and one accepting up to 15 fps. They check the camera engine, MOV output, file publishing, timing, rotation, PCM audio and recovery to 1080p. A full-size synthetic JPEG test frame is used to write four variable-timing clips. FFprobe checks the stream metadata and FFmpeg decodes the files.

Color tests include malformed files, lookup-table ordering, intensity, domain mapping, 65-point tables, cache reload, export and re-import, EXIF orientation and RAW pairing. A desktop JPEG codec stands in for Android Bitmap operations. FFmpeg also decodes full-resolution original and monochrome video and photo samples to check their colors.

For optional shader checks on Linux, install NumPy, skia-python and PyOpenGL with Mesa EGL and OpenGL ES libraries available. Run `RUN_SHADERS=1 bash tests/test.sh`. This compares 32,768 reference pixels from the photo transform with the preview shader in Skia and the video shader using an external EGL image. These desktop test packages are separate from the APK.

The host tests use Android API test doubles. The simulation verifies HDR session selection and substitutes a test recorder for the hardware codec. No physical POCO F6 or Android emulator was available. Actual preview, exposure, flash timing, autofocus movement, stabilization, audio sync, reprocessing and recorded video quality require checks on the phone.
