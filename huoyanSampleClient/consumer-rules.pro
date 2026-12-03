# 两套 AIDL 客户端仅在 Java 包名上隔离，Parcelable 字段和服务描述符保持 SDK 线契约。
-keep class cc.huoyan.app.aidl.** { *; }
-keep class cc.huoyan.sample.sdk.client.** { *; }
