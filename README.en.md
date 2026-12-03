# HuoYan Food Sampling Client v2.0.0

An Android food sampling application for canteens, restaurants and central kitchens. It combines dish learning and recognition, stable weighing, optional operator face verification, local sample records and label printing. The client JAR can also be integrated into your own Android application.

[简体中文](README.md) · [GitHub](https://github.com/huoyan-ai-opensource/huoyan-opensource-sample-android) · [Download v2.0.0](https://github.com/huoyan-ai-opensource/huoyan-opensource-sample-android/releases/tag/v2.0.0) · [Quick start](docs/quickstart.md) · [Documentation](docs/README.md) · [HuoYan website and activation](https://www.huoyan.cc)

Application source retains the repository's existing [Apache License 2.0](LICENSE). The recognition engine, models and device authorization are supplied by a separately installed HuoYan SDK. Libraries, fonts and scale components retain their own [third-party terms](THIRD_PARTY_NOTICES.md).

## Choose a starting point

| Goal | Start here |
| --- | --- |
| Run the complete application | [Quick start](docs/quickstart.md): install App and SDK, connect and activate, configure cameras and scale, create dishes and staff, learn samples, then record food samples |
| Add recognition to your own application | [English integration guide](huoyanSampleClient/INTEGRATION_GUIDE.en.md) · [Chinese guide](huoyanSampleClient/INTEGRATION_GUIDE.md) · [Java example](huoyanSampleClient/samples/SampleClientExample.java) |
| Develop this repository | [Build](docs/build.md) → [Architecture](docs/architecture.md) → [Testing](docs/testing.md) → [Contributing](CONTRIBUTING.md) |

The App package is `cc.huoyan.opensource.sample`, with versionName `2.0.0` and versionCode starting at `1`. One communication JAR, `huoyan-sample-client-2.0.0.jar`, supplies both material and face APIs. It contains no camera UI, scale or printer driver, business database, recognition engine or model. The external SDK package is `cc.huoyan`; install it separately.

## Features and screens

- Local dishes, service stations and staff. A dish can suggest its linked station; users may change it for the current sample.
- Learning crops each detection box from the same captured frame. Existing SDK samples support paging, retry, deletion and class forgetting. Dish avatars use the earliest available learning thumbnail from the selected SDK.
- Stable weight starts consecutive recognition. Once the configured count is met, the App freezes the original image, detection boxes and weight for user confirmation. Face and sampling confirmation counts are independently adjustable from 1 to 10, with a default of 3.
- Optional operator face verification, disabled by default. Recognition runs automatically, followed by a name and small circular avatar confirmation. The complete matched frame is retained with that record.
- Sample details show the original dish image and an optional face image, with enlargement. Historical records without images remain readable. Search, today's records and manual reprints are available.
- USB UVC / Camera2 cameras with separate material and face settings; USB serial, device serial and Aclas scales; USB ESC/POS label printing.
- Local AIDL or LAN WebSocket connection, activation and model status, Chinese and English UI.

| Home | Sampling |
| --- | --- |
| ![Food sampling home](docs/images/home-landscape-en.png) | ![Sampling workspace](docs/images/sampling-landscape-en.png) |

[More Chinese and English screens](docs/images/README.md). Public screenshots use demonstration records and synthetic images. Their device status does not establish recognition accuracy or physical printing acceptance.

## Requirements

Android API 24+; local AIDL requires API 27+. The default WebSocket endpoint is `ws://127.0.0.1:18086/ws`. Material recognition requires the corresponding capability, valid authorization and a ready model. Enabling face verification also requires face support. Contact [HuoYan](https://www.huoyan.cc) to confirm device, chip, host package, authorization and model compatibility.

A successful connection, initialization or activation does not by itself prove readiness. Query the actual state before enabling business actions; see [SDK integration](docs/sdk-integration.md). New sampling uses fresh, stable scale readings. Calculations retain kg precision and display grams; there is no manual-weight bypass.

## Build and distribution

Use JDK/JBR 17, Android SDK 33, AGP 7.4.2 / Gradle 7.5 and Java 11 source compatibility. Copy `local.properties.example` to an untracked `local.properties` and set your Android SDK path.

```bash
bash gradlew :app:assembleDebug
bash gradlew :app:testDebugUnitTest :huoyanSampleClient:testDebugUnitTest
bash gradlew :huoyanSampleClient:verifyAppSdkJar :huoyanSampleClient:compileExample
```

On Windows use `.\gradlew.bat`. After changing communication source, run `:huoyanSampleClient:updateAppSdkJar` before rebuilding the App. The client module exports the JAR and distribution ZIP. See [build instructions](docs/build.md) and [release requirements](docs/releasing.md) for signing and artifact checks.

GitHub `v2.0.0` provides six assets: a signed Release APK, the client ZIP, the standalone JAR, Chinese and English Word integration guides, and `SHA256SUMS`. The Word files contain the full integration guides and use identical names and bytes in `app/src/main/libs/`, the ZIP's `docs/`, and Release Assets. The default APK uses the [public Demo signature](signing/README.md) for non-commercial open-source experiments and tests. Production integrations must use their own private signing identity.

Build verification and release workflows run manually; pushing code or a tag does not publish automatically. Release preparation checks the actual APK package, version and signature, source JAR, complete runtime libraries, guide provenance and five payload checksums, and records the source commit. See [CHANGELOG.md](CHANGELOG.md).

[Test documentation](docs/testing.md) describes coverage and hardware limits. Version-specific results must come from that version's actual reports; earlier or synthetic tests do not establish acceptance of the new version against real models.

## Documentation and support

[Architecture](docs/architecture.md) · [Compatibility](docs/version-compatibility.md) · [Client JAR](huoyanSampleClient/README.en.md) · [Screenshots](docs/images/README.md) · [Security reporting](SECURITY.md)

The UI, cameras and weighing flow reference the [HuoYan receiving application](https://github.com/huoyan-ai-opensource/huoyan-opensource-receipt-android). Material communication and some hardware components originate from the HuoYan retail client. Existing `receipt_*` resource names preserve shared UI conventions; sampling business code remains separate.

For activation, package registration and private support, use the [official website](https://www.huoyan.cc). Include App / JAR / SDK versions, hardware and redacted logs when reporting ordinary bugs. Keep activation codes, face and sample photos, business records and production signing keys private.
