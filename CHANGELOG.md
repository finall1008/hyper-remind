## 岛记 HyperRemind 0.1.0

首个正式签名版本，面向 HyperOS 4 / Android 17（零前台服务）：

- **到期提醒上超级岛**：到点通过 Android 17 原生实时活动（`Promoted Ongoing`）挂上超级岛，缩回态直接展示提醒标题，展开态提供「完成」及可自定义两档延后（默认 5 分钟 / 30 分钟），支持无限次连续延后且重复提醒不漂移。
- **小米日历同款倒计时上岛**：识别到 HyperOS 自动启用焦点协议（`param_v2 + HyperChronometer`）实现杀进程仍秒级跳动的原生倒计时（配合 HyperModifier 关闭白名单），同时保留纯原生实时动态兜底开关。
- **小爱语音日程自动接管**：零前台服务双路监听系统日历（`PROVIDER_CHANGED` 防抖 + `JobScheduler TriggerContentUri`），自动识别「开始=结束」或自定义短跨度且开启提醒（含小米闹钟）的日程，静默原日历提醒/闹钟并转为超级岛提醒；支持两档提醒自动转倒计时，以及一键还原回原日历提醒。
- **时效保障与原生界面**：默认采用 `AlarmManager.setAlarmClock()` 穿透 Doze 休眠；界面全部采用 Miuix / TeakUI 原生控件，单页提醒列表 + 设置二级页日历接管。
