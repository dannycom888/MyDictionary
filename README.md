# 我的字典 / My Dictionary

本地 MDict 词典阅读器，替代 BlueDict：直接读取现有的 `.mdx` / `.mdd`
词典文件，纯离线、无 INTERNET 权限。

- 包名 `com.dannycom888.mydictionary`，与 My Reading / My Pictures /
  My Notepad 同一共享 keystore 签名。
- 首次打开自动在内部存储根目录建好 `MyDictionary/Dicts/` 与
  `MyDictionary/AudioLib/`（MediaStore 建夹，免权限）。用文件管理器把
  词典的整个子文件夹（.mdx + .mdd + 同名 .css/.js/.png）拷进 `Dicts/`，
  把 `sound.mdd` / `sound_us.mdd` 拷进 `AudioLib/`，App 自动扫描识别。
- 读取拷入文件需要「全部文件访问」授权（Android 11+ 对非媒体文件的
  系统限制），或在 App 里选一次 MyDictionary 文件夹（SAF 备选）。
- 多本词典联合查词：输入联想合并全部启用词典，词条页按词典分段、
  按管理顺序排列；词典管理页可启用/停用、上下排序。
- 词条完整渲染原始 HTML/CSS/JS，图片等资源从配对 .mdd / 同文件夹散
  文件解析；`entry://` 链接跳转查词，`sound://` 与「发音」按钮从
  AudioLib / 词典 .mdd 播放音频，没有音频时可用系统朗读（TTS）兜底。
- MDX 解析为 readmdict 逻辑的 Kotlin 移植，已在用户真实样本
  （Longman Language Activator，Encrypted="2"）上验证：19,312 词头
  全部可查。Encrypted 含 0x01 的注册加密词典、LZO 压缩的旧版词典
  v1 不支持。

## 构建

```bash
./gradlew assembleRelease   # 签名读根目录 keystore.properties（不入库）
./gradlew testDebugUnitTest # 含真实样本回归（样本缺失时自动跳过）
```
