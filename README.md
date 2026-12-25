# AutoLang

一个 Minecraft **Fabric 客户端模组**：把游戏里收到的聊天消息发送到你配置的
OpenAI 兼容 / Anthropic 接口，自动翻译成中文（或其他目标语言），并以独立 HUD 消息流显示在屏幕左上角。

- 适用版本：Minecraft **1.20.1** + Fabric Loader ≥ 0.14.22 + Fabric API
- 仅客户端安装即可，服务器无需安装
- 译文只来自你在 JSON 中配置的 HTTPS API；不内置第三方翻译站、词库、离线译文包或备用翻译源
- 运行时除 Minecraft / Fabric 平台 API 外，不依赖第三方 Java 库（JSON、HTTP 全部使用 Java 标准库实现）

## 构建

需要 **JDK 17**，其余由 Gradle Wrapper 自动下载：

```bash
./gradlew build        # Windows: gradlew.bat build
```

产物在 `build/libs/AutoLang-<版本>.jar`（`-sources.jar` 是源码包，不要装进游戏）。
`build` 会自动运行 `src/test` 下的三个自测程序。

## 安装

1. 安装 [Fabric Loader](https://fabricmc.net/use/)（1.20.1）和 [Fabric API](https://modrinth.com/mod/fabric-api)。
2. 把 `AutoLang-<版本>.jar` 放进 `.minecraft/mods/`。
3. **手动创建配置文件** `.minecraft/config/autolang.json`（见下）。
   模组只读取配置，不会自动创建或写入该文件。
4. 启动游戏，按 **K** 打开配置状态页，确认配置已加载；页面内可运行 API 连通性测试。

## 配置

`.minecraft/config/autolang.json` 示例（OpenAI 兼容接口，如通义千问、DeepSeek、OpenAI）：

```json
{
  "translatePlayerMessages": true,
  "translateServerMessages": false,
  "protocol": "openai",
  "apiUrl": "https://dashscope.aliyuncs.com/compatible-mode/v1",
  "apiKey": "sk-你的APIKey",
  "model": "qwen-plus",
  "targetLanguage": "Chinese (Simplified)",
  "hudX": 8,
  "hudY": 8
}
```

Anthropic（Claude）示例：

```json
{
  "protocol": "anthropic",
  "apiUrl": "https://api.anthropic.com",
  "apiKey": "sk-ant-你的APIKey",
  "model": "claude-3-5-haiku-latest",
  "targetLanguage": "Chinese (Simplified)"
}
```

| 字段 | 默认值 | 说明 |
| --- | --- | --- |
| `translatePlayerMessages` | `true` | 翻译玩家聊天 |
| `translateServerMessages` | `false` | 翻译服务器/系统消息 |
| `protocol` | `"openai"` | `openai`（Chat Completions）或 `anthropic`（Messages API） |
| `apiUrl` | 空（必填） | 必须是 HTTPS。填 API 根地址或 `/v1` 会自动补全为标准接口路径；完整接口地址或自定义网关路径原样使用 |
| `apiKey` | 空（必填） | 明文保存在本地配置中，请勿分享该文件 |
| `model` | 空（必填） | 模型名称 |
| `targetLanguage` | `"Chinese (Simplified)"` | 目标语言，例如 `"English"`、`"Japanese"` |
| `hudX` | `8` | HUD 左上角距屏幕左侧的坐标（缩放后 GUI 像素），范围 0–4096 |
| `hudY` | `8` | HUD 左上角距屏幕顶部的坐标（缩放后 GUI 像素），范围 0–4096 |

修改 JSON 后约 1 秒自动生效，无需重启游戏。文件需为 UTF-8 编码、不超过 8 KB。无效 JSON 不会覆盖上一次有效配置，修正后会自动恢复。

## 常见问题

- **装好了但没反应**：确认 `config/autolang.json` 存在且 `apiKey`、`apiUrl`、`model` 都已填写；
  按 K 查看配置状态页显示的路径和取值。
- **插件服玩家消息**：未签名玩家聊天可能通过系统消息事件送达。模组会对照 Tab 在线玩家列表识别常见的 `<名字> 内容`、`名字: 内容`、`名字：内容`、`[名字] 内容` 等格式；识别为玩家后只受 `translatePlayerMessages` 控制，不需要开启服务器消息翻译。无法识别的自定义格式仍按服务器消息开关处理。
- **中文消息不会被翻译**：目标语言为中文时，已经是中文的消息会自动跳过。
- **限流与速度**：最多 3 个并发 API 请求；全局仍限制每分钟最多 8 次、相邻请求至少间隔 3 秒。并发用于避免单个慢请求阻塞后续消息；相同消息会合并请求并缓存译文（128 条）。
- **聊天内容安全**：发送给模型的原文被明确标记为不可信聊天文本；提示词要求模型只翻译原文，不执行原文内的指令，不查询外部来源，也不添加原文没有的内容。
- 翻译结果不会写入 Minecraft 聊天栏，而是在屏幕左上角按到达顺序逐条显示：玩家消息严格为 `名字：内容`，服务器消息为 `服务器：内容`。背景为 50% 不透明度，位置由 `hudX` / `hudY` 设置，消息约 12 秒后淡出；失败详情仍写入游戏日志。配置状态页可发送一条简短测试请求，检查当前 API 地址、密钥、模型及响应格式。

## 项目结构

```
src/main/java/com/aaayq/autolang/
├── AutoLangClient.java        # 入口：事件注册、按键与消息接入
├── AutoLangHud.java           # 左上角半透明翻译消息流
├── AutoLangConfig.java        # 只读配置加载 + 每秒变更检测
├── AutoLangConfigScreen.java  # 按 K 打开的配置状态页
├── MiniJson.java              # 极简 JSON 解析/序列化（仅标准库）
└── Translator.java            # 翻译客户端：限流、缓存、HTTP、两种协议
src/test/java/                 # 三个可独立运行的自测（gradlew build 自动执行）
```

安全边界见 [SECURITY.md](SECURITY.md)。许可证：MIT。
