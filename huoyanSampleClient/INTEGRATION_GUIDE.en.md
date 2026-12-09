# HuoYan Sample Client integration guide

Applies to client JAR 2.0.2. The complete application is HuoYan Food Sampling Client v2.0.0, versionCode 1.

[简体中文](INTEGRATION_GUIDE.md) · [Compilable Java example](samples/SampleClientExample.java)

## 1. Distribution and responsibilities

| Component | Purpose |
| --- | --- |
| Client JAR | `huoyan-sample-client-2.0.2.jar`, containing material and face APIs |
| Distribution ZIP | JAR, runtime libraries and checksums, bilingual Markdown, Chinese and English Word guides in `docs/`, sample, shrinker rules and notices |
| Chinese Word guide | `huoyan-sample-client-2.0.2-integration-guide.zh-CN.docx` |
| English Word guide | `huoyan-sample-client-2.0.2-integration-guide.en.docx` |
| Recommended facade | `cc.huoyan.sample.sdk.client.HuoyanSampleClient` |
| Material compatibility API | `cc.huoyan.sdk.client.HuoyanSdkClient` and its existing models |
| External SDK | Separately installed `cc.huoyan`; owns authorization, models, engine and shared samples |
| Host requirements | Android API 24+ / Java 11; local AIDL requires API 27+ |

App, JAR and SDK versions are managed independently. The JAR provides no camera UI, scale, printer, business database, weight gate or user confirmation. Implement these in the host. Contact [HuoYan](https://www.huoyan.cc) to confirm device, chip, host package, authorization and model support before using real recognition.

`scripts/build-integration-guides.py` generates the Word guides from this Markdown guide and its Chinese counterpart into `app/src/main/libs/`. The distribution ZIP's `docs/` and GitHub Release Assets use the same filenames and bytes. Each Word file records its Markdown SHA-256 in `META-INF/source.json`. After editing a guide, regenerate and visually review Word before `clientDistribution`. Release preparation verifies the document, version, source hash and identical content in all three locations; it does not convert or rename Word files.

The standard release includes a signed APK, the client ZIP, the standalone JAR, both Word guides, and `SHA256SUMS`. The APK filename follows the app version, and the client assets follow the JAR version. The checksum file lists the five payloads. See the [release process](../docs/releasing.md).

## 2. Configure the host

Place the single client JAR in `app/libs/`. Remove the old material and receiving communication JARs to avoid duplicate classes. Plain JARs carry no Gradle runtime dependency metadata. Use the dependencies below, or the complete `libs/` supplied in the distribution ZIP; do not include both copies.

```groovy
android {
    compileSdk 33
    defaultConfig { minSdk 24 }
    compileOptions {
        sourceCompatibility JavaVersion.VERSION_11
        targetCompatibility JavaVersion.VERSION_11
        coreLibraryDesugaringEnabled true
    }
}
dependencies {
    implementation files('libs/huoyan-sample-client-2.0.2.jar')
    implementation 'com.google.code.gson:gson:2.11.0'
    implementation 'org.java-websocket:Java-WebSocket:1.5.2'
    implementation 'com.alibaba:fastjson:1.2.47'
    implementation 'com.squareup.okhttp3:okhttp:4.10.0'
    implementation 'org.jetbrains.kotlin:kotlin-stdlib-jdk8:1.8.20'
    coreLibraryDesugaring 'com.android.tools:desugar_jdk_libs:1.1.5'
}
```

Gradle resolves Java-WebSocket, OkHttp and Kotlin transitive dependencies. When using the ZIP's JARs directly, retain the runtime libraries and their notices. The host Android SDK supplies Android APIs. The client does not require the App's Aclas, UVC or printing components.

Configure the host Manifest; a JAR does not merge one:

```xml
<uses-permission android:name="android.permission.INTERNET" />
<queries><package android:name="cc.huoyan" /></queries>
<application android:usesCleartextTraffic="true" />
```

Merge the application attributes into your existing node. A `ws://` endpoint or HTTP image URL requires the host network security policy to allow the actual destination. The host camera implementation requests its own camera permission.

Use the supplied `consumer-rules.pro` and embedded `META-INF/proguard` rules for R8 / ProGuard. Hosts using the compatibility API should also preserve its public API and models:

```proguard
-keep class cc.huoyan.sample.sdk.client.** { *; }
-keep class cc.huoyan.sdk.client.** { *; }
-keep class cc.huoyan.app.aidl.** { *; }
```

## 3. Connection and thread ownership

The recommended facade uses `cc.huoyan.sample.sdk.client.SdkConfig`. Do not confuse it with the compatibility package's configuration class.

| Configuration | Use |
| --- | --- |
| `SdkConfig.aidl()` / `localAidl()` | Same device, API 27+, with Application Context |
| `SdkConfig.localWs()` | A running local service at `ws://127.0.0.1:18086/ws` |
| `SdkConfig.lan(ip)` | LAN IPv4, using the same port and path |
| `SdkConfig.websocket(url)` | Explicit WS URL with host and port; no user info, query or fragment |

Material, face and shared authorization target the same selected SDK. AIDL material service is `cc.huoyan.app.comm.SdkCommService`; face service is `cc.huoyan.face.app.comm.SdkCommService`. The client preserves original service descriptors. Do not rewrite wire types to match your host package or silently switch devices when a domain fails.

Create, call and close each `HuoyanSampleClient` on the same serial background thread. A closed instance cannot be reused. Deliver results only to the still-current host page and connection.

```java
ExecutorService worker = Executors.newSingleThreadExecutor();
worker.execute(() -> {
    SdkConfig config = SdkConfig.websocket("ws://127.0.0.1:18086/ws");
    try (HuoyanSampleClient client = new HuoyanSampleClient(applicationContext, config)) {
        client.connect();
        client.initialize();
        SdkSnapshot state = client.inspect();
        // Check required capabilities, authorization and models before recognition.
    } catch (Exception failure) {
        // Report the actual failure; never replay an unknown write automatically.
    }
});
```

Import `java.util.concurrent.*` and the facade types; the host supplies `applicationContext`. A longer operation may retain the instance on its serial queue and close it when ownership ends. Never block the UI thread for network access or image decoding. The WS-only constructor does not start the SDK; start the target service first. AIDL also needs an installed, bindable SDK.

The compatibility `HuoyanSdkClient.connect()` is asynchronous, while its remote methods block. Wait for `isConnected()`, call `initialize()` and `getStatus()` in the background, and inspect result codes. This differs from the recommended facade's synchronous connection and exception contract.

## 4. Authorization and model readiness

Successful `connect()`, `initialize()` or `activate()` does not prove readiness. Query `inspect()` and evaluate `SdkSnapshot.object` and `.face` for the business capability you need:

- State is `READY` or `OFFLINE`.
- `certificateValid` and `modelReady` are explicitly `true`.
- `keyLost` is not `true`, and the error field does not report failure.
- Material recognition needs `recognize`; learning needs `learn`. Face verification needs `detectFace` and its ready model.

Unknown fields are not success. A material-only host evaluates material readiness independently. Device discovery or a read-only connection probe does not activate a device.

Use `queryLicenseModels(SdkDomain.OBJECT, activationCode)` to obtain actual models, let the operator select a model code, then submit `activate(...)` once. Query `inspect()` again and wait for model readiness. The domain argument retains a compatible API shape; shared authorization does not create separate device identities. After activation timeout or disconnect, query status before deciding what to do next.

## 5. Dish recognition, learning and images

A `clazz` is a string of 1–50 letters or digits. Preserve leading zeros. The host owns dish names, stations and other business attributes. JPEG input must be nonempty and no larger than 32 MiB; detection width and height must match its actual pixels.

```java
List<float[]> boxes = client.detect(frozenJpeg, width, height);
String clazz = client.recognize(frozenJpeg);
long sampleUid = client.learn(selectedClazz, croppedJpeg);
SdkLearningPage history = client.learningImages(selectedClazz, 1, 24);
```

`detect()` returns normalized `[x,y,w,h]` relative to the submitted image. `recognize()` expects one item; handle no-item or multiple-item outcomes explicitly. Do not select an arbitrary item and treat it as confirmed. If you crop a recognition region first, account for its offset and scale when mapping boxes back to the full frame.

The host crops the learning image before calling `learn()`. Keep the frame and its detection boxes together, round left and top down and right and bottom up, then clamp to the image. The sampling app sends packed RGB888 over AIDL and JPEG over WS. For WS detection and recognition, an in-range NV21 frame goes directly to the JPEG encoder with the recognition crop. The app saves the evidence photo separately and crops learning samples using boxes from the same frame.

RGB888, JPEG, and PNG images are limited to 4096 pixels per side and 8388608 pixels in total. A packed RGB888 frame can be at most 24 MiB and an encoded image at most 32 MiB. The material client uses `SdkImage.rgb888(...)` or `SdkImage.encoded(...)` to send RGB888, JPEG, or PNG over WS in the caller's chosen format. Set both JPEG or PNG dimensions to 0 to have the SDK read them from the image. The sampling app scales larger camera frames proportionally before inference. AIDL uses shared memory for larger images and falls back to at most 256 KiB of inline data.

Stop learning at the first failed or unknown write and keep confirmed sample UIDs. Query the samples before deciding whether to retry.

`learningImages(clazz,page,size)` starts at page 1, with size 1–100. Keep actual UIDs even when `available=false`. Load images only from SDK-provided HTTP(S) URLs, never guessed private paths. First-page failure shows a retry state, not an empty history. A later-page failure retains existing images and retries the same page.

`forgetImage(uid)` removes one sample; `forget(clazz)` removes a class. Require user confirmation and retain the original connection and client. A device change while confirmation is open invalidates that operation.

## 6. Staff identity and face samples

The RGB888 face methods accept packed HWC data of exactly `width × height × 3` bytes and must follow the image dimension limit above. The WS encoded-image methods also accept `jpeg` and `png`. Use RGB888 for direct AIDL face calls. Normalize rotation and mirroring in the host.

| Method | Result and host responsibility |
| --- | --- |
| `detectSingleFaceBounds(rgb,w,h)` | Requires exactly one valid face and returns normalized bounds; no face or multiple faces throws |
| `faceRegister(rgb,w,h,personId)` | Registers the supplied RGB image under a positive staff ID and returns a sample UID |
| `faceIdentify(rgb,w,h)` | Returns `SdkFaceIdentity`; `matched=false` is a normal unknown-person result |
| `detectSingleFaceBoundsEncoded(image,format)` / `faceIdentifyEncoded(image,format)` | Detect or identify a face from an encoded WS image |
| `faceRegisterEncoded(image,format,personId)` | Register a cropped encoded sample over WS and receive its UID |
| `faceUserSamples(personId)` | Actual UIDs and available image URLs; older SDKs may return only UIDs |
| `faceUserCount()` | SDK staff count, not the host's active-staff list |
| `faceForgetByUid(uid)` / `faceForget(personId)` | Remove one sample / all samples for a staff ID after user confirmation |

The app checks the full frame for one face and expands the same-frame bounds by 15% to crop the learning sample. Detection and identification use the same full frame. The app sends RGB888 over AIDL and JPEG over WS. Store the business `personId` and sample `uid` separately.

After a match, confirm that the person exists in the host, is active and belongs to the selected SDK. Other applications may share the SDK library. Accumulate independent frames, then let the user confirm the name and small avatar. Archive the final matched full frame, not a learning avatar or a newer frame captured when the button was pressed.

## 7. Host sampling workflow

Weight gates and user confirmation belong to the App layer, not the JAR. The complete App requires a scale reading no more than 2 seconds old, at least 20 g, and stable for 600 ms. It then accumulates matching independent frames according to the 1–10 setting, default 3. A stable weight change over 5 g, scale failure or page interruption invalidates the old candidate.

Retain the frame, boxes, weight, connection and operator ownership for the same recognition cycle. Only a dish correction adds the same-frame crop to the final class. Store the original dish frame and optional face evidence; never invent missing historical evidence using learning thumbnails. SDK success is neither business persistence nor physical printer output.

## 8. Errors, cancellation and verification

The facade's `SdkException.getCode()` retains SDK error codes; a transport error may have no code. `isResultUnknown()` means the request may already have executed. The compatibility API returns `BaseResult`: `code=0` means request success, `40009 / RESULT_UNKNOWN` means unknown outcome, and `40010 / NOT_EXECUTED` means explicitly not executed. A null result does not prove that nothing was written.

Cancellation or interruption cannot guarantee rollback of a sent request. Read requests may be retried after confirming the connection. For an unknown write, inspect authorization, samples or the business result first. Reject stale UI callbacks after a dish, SDK, page or frame change.

Run client unit tests, `:huoyanSampleClient:compileExample` and `verifyAppSdkJar`, then validate the host using isolated data, random loopback endpoints and synthetic images. Finally test the actual target SDK, cameras, scale and printer. Synthetic tests do not establish real model accuracy.

See [module build](README.en.md), [architecture](../docs/architecture.md), [build](../docs/build.md), [release requirements](../docs/releasing.md) and [third-party notices](../THIRD_PARTY_NOTICES.md).
