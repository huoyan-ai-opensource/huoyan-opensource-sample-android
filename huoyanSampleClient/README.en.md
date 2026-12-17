# HuoYan Sample Client 2.0.2

One `huoyan-sample-client-2.0.2.jar` supplies material and face communication APIs for your Android application. This module builds from source rather than renaming old JARs. See [source origins](SOURCE_ORIGINS.md).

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

On Windows use `.\gradlew.bat`. The JAR is written to `build/outputs/jar/`, and the ZIP to `build/distributions/`. The App consumes `../app/src/main/libs/huoyan-sample-client-2.0.2.jar`; normal App builds do not refresh it.

`clientDistribution` requires the four bilingual Markdown documents and both Word guides, compiles the example and runs Release unit tests. Its ZIP contains the JAR, complete runtime dependencies, `runtime-dependencies.json`, both Word guides in `docs/`, samples, shrinker rules and notices. The dependency manifest records the resolved coordinates and SHA-256 of every runtime library; release preparation verifies each file. The host still configures its Manifest, permissions and model-readiness checks.

The Word files are `huoyan-sample-client-2.0.2-integration-guide.zh-CN.docx` and `.en.docx`. `scripts/build-integration-guides.py` generates them from the complete Markdown guides into `app/src/main/libs/`. Source files, ZIP `docs/` and Release Assets keep identical names and bytes. Each document embeds the Markdown normalized to LF and its source checksum; regenerate and visually review Word after editing a guide. See the [six release assets](../docs/releasing.md).

Remove any legacy split communication JARs when upgrading to avoid duplicate classes. Use `cc.huoyan.sample.sdk.client.HuoyanSampleClient` as the unified sampling and face facade; the material compatibility package `cc.huoyan.sdk.client` remains unchanged.

See [build](../docs/build.md), [testing](../docs/testing.md), [releasing](../docs/releasing.md), the existing root [LICENSE](../LICENSE) and [third-party notices](../THIRD_PARTY_NOTICES.md). Obtain the external SDK APK, models and activation separately.
