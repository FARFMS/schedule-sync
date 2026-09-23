# ADR-0001: Android 技术栈
- Kotlin 2.1.21 + AGP 9.4.0 + Compose BOM 2026.04.01（与服务端 Kotlin/Ktor 3.1.3 同代）
- 不引 DI 框架（Hilt/Koin）：手工 App 容器，两用户规模 YAGNI
- 不引 navigation 库：三页签+编辑页用自研 AppState + AnimatedContent，动画全控（spec 苹果式动效硬指标）
- Room 2.8.5 + KSP；同步 = schedule_version 版本号，无推送（spec 5.1）
- 版本锚定 2026-09-23；解析失败同稳定线内升级并记 concern
