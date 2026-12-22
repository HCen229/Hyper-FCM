package io.github.hcen229.hyperosfcmfix.core

object Changelog {
    const val CURRENT_VERSION_TAG = "v0.1.1"
    const val CURRENT_RELEASE_DATE = "2026-12-22"

    val currentNotes: String = """
        v0.1.1 更新内容
        • 重构「关于」页面：点击版本号直接展开当前版本内置文本日志，源代码行直达 GitHub 仓库。
        • 静默检查更新与忽略版本：启动时自动静默检查，有新版本时以底部抽屉展示更新日志并提供「更新」与「忽略此版本」；已是最新版时不再弹窗误导。
        • GitHub API 限额兜底：新增 ETag 条件缓存并在 403/429 限流时自动回退读取公开 releases.atom，过滤无意义的 Full Changelog 链接行。
        • 新增「问题反馈」抽屉：自动汇总脱敏设备、系统与后端状态，支持一键复制诊断日志或预填提交 GitHub Issue。
        • 修复退后台自动释放体验：软件内跳转 Shizuku / 系统设置 / 浏览器不再误杀前端进程，切后台保留多任务卡片且可正常点击恢复。
    """.trimIndent()
}
