# 岛记 HyperRemind

面向 HyperOS 4（Android 17）的零前台服务超级岛提醒事项应用，基于 `TeakUI` + `Miuix` 液态玻璃组件体系构建。

## 核心特性

- **零前台服务常驻超级岛**：基于 Android 16/17 原生 `Promoted Ongoing`（实时动态）挂载提醒到期卡片，不依赖任何 `ForegroundService`，应用进程被杀后依然常挂超级岛；缩回态直接显示经安全清洗的提醒标题，并通过 10 小时低频保活重置 HyperOS 12 小时自动撤岛超时，真正做到直到点击完成或延后才消失。
- **一键完成 + 两档自定义延后**：展开态原生单行 3 按钮（默认 `完成` / `5分钟后` / `30分钟后`），全部由后台 `BroadcastReceiver` 无感处理，不打断当前操作；支持自定义延后档位与重复周期。
- **打通语音助手日程提醒**：通过系统托管的 `JobScheduler TriggerContentUri`（0.5–1.5s）+ `PROVIDER_CHANGED` 双路零后台监听日历变更，自动识别满足「开始=结束或短时间跨度（可自定义）且开启提醒（含小米闹钟提醒）」的日程，自动删除原日历提醒以静默重复通知与闹钟响铃，并在本应用创建提醒（支持一键还原回日历）。
- **小米原生日历同款倒计时上岛**：支持手动显式开启倒计时、识别小米日历 `is_countdown_reminder` 标记，以及自动识别两档提醒（如「提前 5 分钟 + 开始时」）；识别到 HyperOS 时默认启用焦点协议（`miui.focus.param`，需系统允许或 HyperModifier 解除白名单），实现缩回态「左标题 + 右系统原生秒级倒计时」且 0 唤醒；也可在设置中随时切回免白名单的原生 `Promoted Ongoing` 倒计时模式。
- **秒级时效保障**：核心到点与倒计时启动闹钟默认使用 `AlarmManager.setAlarmClock()` 穿透深度休眠（Doze），误差 < 1 秒，并内置开机/改时/权限体检恢复机制。

## 构建

环境：JDK 21、Android SDK Platform 37.2、Build Tools 37.0.0。

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

## 许可

GPL-3.0。界面组件 `TeakUI` 来自 [bdFun](https://github.com/QxTeak/bdFun)（GPL-3.0），依赖 [Miuix](https://github.com/miuix-kotlin-multiplatform/miuix)（Apache-2.0）。
