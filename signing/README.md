# 公开 Demo 签名

`huoyan-sample-demo.jks` 是本项目生成并公开的演示密钥，只用于非商业实验与测试。所有人都能取得该密钥，不能用作生产身份或正式发行签名。

- alias：`huoyan-sample-demo`
- storePassword / keyPassword：`huoyan-demo`
- RSA 2048，有效期 3650 天；Debug 和默认 Release 使用同一签名，方便演示版本之间覆盖测试。

正式发行在未入库的 `local.properties` 中完整配置：

```properties
signing.storeFile=path/to/your-release.jks
signing.storePassword=your-store-password
signing.keyAlias=your-release-alias
signing.keyPassword=your-key-password
```

只配置部分参数时构建会失败；全部未配置时才使用 Demo 签名。不得提交正式私钥、真实密码或私有绝对路径。更换签名不能直接覆盖安装旧签名的同包名应用，必须另行安排保留业务数据的迁移；不要用清数据处理签名不一致。

## English

The included `huoyan-sample-demo.jks` is a deliberately public demonstration key for non-commercial experiments and tests. It provides no production identity. Debug and default Release builds use this key; configure all four signing properties in an untracked `local.properties` file for your own release. Partial configuration fails the build. Do not commit production keys or credentials, and plan a data-preserving migration when changing an installed app's signing certificate.
