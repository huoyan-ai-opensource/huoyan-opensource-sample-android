# HuoYan Sample Client 2.0.0

One `huoyan-sample-client-2.0.0.jar` supplies material and face communication APIs for your Android application. This module builds from source rather than renaming old JARs. See [source origins](SOURCE_ORIGINS.md).

[简体中文](README.md) · [English integration guide](INTEGRATION_GUIDE.en.md) · [Chinese guide](INTEGRATION_GUIDE.md) · [Java example](samples/SampleClientExample.java)

## APIs and scope

- `cc.huoyan.sample.sdk.client.HuoyanSampleClient`: a facade used serially on one background thread for material recognition, learning and sample management; face detection, registration, identification and sample management; status, activation and discovery.
- `cc.huoyan.sdk.client.HuoyanSdkClient`: the existing public material API and models remain available for compatibility.
- Java 11 / Android API 24+; local AIDL requires API 27+. WS defaults to `ws://127.0.0.1:18086/ws`. Material and face operations target the same selected SDK.
- No Activity, camera, scale, printer, business database, recognition engine, model or device authorization is included. A plain JAR merges neither your Manifest nor Gradle dependencies.

## Build tasks

Run at the repository root:

```bash
bash gradlew :huoyanSampleClient:clientJar
bash gradlew :huoyanSampleClient:updateAppSdkJar
bash gradlew :huoyanSampleClient:verifyAppSdkJar :huoyanSampleClient:compileExample
bash gradlew :huoyanSampleClient:clientDistribution
```

On Windows use `.\gradlew.bat`. The JAR is written to `build/outputs/jar/`, and the ZIP to `build/distributions/`. The App consumes `../app/src/main/libs/huoyan-sample-client-2.0.0.jar`; normal App builds do not refresh it.

`clientDistribution` requires the four bilingual Markdown documents, compiles the example and runs Release unit tests. Its ZIP contains the JAR, runtime dependencies, samples, shrinker rules and notices. The host still configures its Manifest, permissions and model-readiness checks.

Remove the old `huoyan-sdk-client-2.0.0.jar` and `huoyan-receipt-client-2.1.0.jar` when migrating. The former receiving facade becomes `cc.huoyan.sample.sdk.client.HuoyanSampleClient`; the material compatibility package remains unchanged.

See [build](../docs/build.md), [testing](../docs/testing.md), [releasing](../docs/releasing.md), the existing root [LICENSE](../LICENSE) and [third-party notices](../THIRD_PARTY_NOTICES.md). Obtain the external SDK APK, models and activation separately.
