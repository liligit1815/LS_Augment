package ls.augment.com;

import java.util.Arrays;
import java.util.List;

/** Game additions; existing LS shoulder execution, super-resolution and combo speed stay authoritative. */
public final class GameOptions {
    public static final String WATERMARK_UNLIMITED = "ls_augment_game_watermark_unlimited";
    public static final String QUICK_SWITCH = "ls_augment_tgk_quick_switch";
    public static final String PLUGINS = "ls_augment_game_plugins_unlocked";
    public static final String PERFORMANCE_MONITOR = "ls_augment_game_performance_monitor";
    public static final String MONITOR_ITEMS = "ls_augment_game_monitor_items";
    public static final String MONITOR_TRANSPARENCY = "ls_augment_game_monitor_transparency";
    public static final String MONITOR_MARGIN = "ls_augment_game_monitor_item_margin";
    public static final String MONITOR_PIN = "ls_augment_game_monitor_long_press_pin";
    public static final String SHOULDER_PIN = "ls_augment_tgk_long_press_pin";
    public static final String COMBO_LIMITS = "ls_augment_combo_extended_limits";
    public static final String COMBO_BUTTON_SIZE_ENABLED = "ls_augment_combo_button_size_enabled";
    public static final String COMBO_BUTTON_SIZE = "ls_augment_combo_button_size";
    public static final int COMBO_BUTTON_SIZE_MIN=50,COMBO_BUTTON_SIZE_MAX=200,COMBO_BUTTON_SIZE_DEFAULT=100;
    public static final String HIDE_DIABLO_DIALOG = "ls_augment_game_hide_diablo_dialog";
    public static final String HIDE_AWAKENING_TIP = "ls_augment_game_hide_awakening_tip";
    public static final String HIDE_POWER_SAVING_TIP = "ls_augment_game_hide_power_saving_tip";
    public static final String COLLAPSE_PANEL = "ls_augment_game_prevent_panel_collapse";
    public static final String REMEMBER_ACTIVE = "ls_augment_game_remember_active";
    public static final String FREE_RECORD = "ls_augment_game_free_record";
    public static final String GAME_RATIO = "ls_augment_game_all_ratios";
    public static final String HIGHLIGHTS = "ls_augment_game_highlights_unlocked";
    public static final String REDMAGIC_TIME = "ls_augment_game_redmagic_time_unlocked";
    public static List<EnhancementOption> options() {
        return Arrays.asList(
            EnhancementOption.toggle(WATERMARK_UNLIMITED,"game","红魔水印字数解限","解除游戏空间自定义水印的 5 个汉字或 10 个英文字母限制；截图和录制继续使用原厂水印。重新打开水印编辑框后生效。"),
            EnhancementOption.toggle(QUICK_SWITCH,"game","肩键方案快捷切换","在原厂肩键方案页勾选参与方案：一个直接应用，两个点击互切，更多以下拉选择。"),
            EnhancementOption.internal(ShoulderQuickSwitchPolicy.KEY,ShoulderQuickSwitchPolicy.EMPTY,ShoulderQuickSwitchPolicy::normalize),
            EnhancementOption.toggle(PLUGINS,"game","开放游戏插件资格","扩展原厂游戏空间的插件支持。超境画质由原厂引擎处理，自动适配处理输入尺寸；首次开启后重新进入游戏，画质和帧率仍在原厂界面选择。关闭后恢复原厂支持范围，已建立的处理会话在重新进入游戏后恢复原厂尺寸。更高档位仍受原厂引擎限制。"),
            EnhancementOption.toggle(PERFORMANCE_MONITOR,"game","自定义性能监测","选择游戏空间性能监控弹窗显示的项目，并调整背景透明度；原有项目沿用原厂数据，新增温度来自实际传感器，功耗为电池净功率（充电时为充电功率）；不可读取时显示不可用。"),
            EnhancementOption.internal(MONITOR_ITEMS,GamePerformanceMonitorConfig.DEFAULT_ITEMS,GamePerformanceMonitorConfig::normalizeItems),
            EnhancementOption.integer(MONITOR_MARGIN,"game","监测项目间距（dp）","在原厂间距上增减相邻项目之间的左右间隔；负值压缩间隔，可使文字重叠。范围按实际项目宽度、字号和屏幕空间计算，0 保留原厂间距；仅一个项目时无可调间隔。",0,-GamePerformanceMonitorConfig.MARGIN_STORAGE_LIMIT,GamePerformanceMonitorConfig.MARGIN_STORAGE_LIMIT),
            EnhancementOption.toggle(MONITOR_PIN,"game","长按固定悬浮窗位置","长按性能监测悬浮窗固定位置，再次长按解除固定；固定后仍可点击，关闭本项恢复拖动。"),
            EnhancementOption.toggle(SHOULDER_PIN,"game","长按固定悬浮窗位置","长按肩键方案快捷切换悬浮窗固定位置，再次长按解除固定；固定后仍可点击切换方案，关闭本项恢复拖动。"),
            EnhancementOption.integer(MONITOR_TRANSPARENCY,"game","背景透明度（%）","调整游戏空间性能监控弹窗的背景透明度。0% 为不透明，100% 为完全透明；文字和图标不受影响。",50,0,100),
            EnhancementOption.toggle(COMBO_LIMITS,"game","扩展连招循环设置","循环次数允许输入六位数字，循环间隔最长可设为一小时。"),
            EnhancementOption.toggle(COMBO_BUTTON_SIZE_ENABLED,"game","一键连招按键大小","调整游戏内连招悬浮按键的大小，图标、进度圈和点击区域同步变化。修改后自动更新已显示的按键，关闭后恢复原厂大小。"),
            EnhancementOption.integer(COMBO_BUTTON_SIZE,"game","按键大小（%）","相对于原厂按键大小调整，100% 为原厂大小。范围 50%～200%，过大时按当前屏幕可用空间缩小；不改变录制内容、播放速度和拖动操作。",COMBO_BUTTON_SIZE_DEFAULT,COMBO_BUTTON_SIZE_MIN,COMBO_BUTTON_SIZE_MAX),
            EnhancementOption.toggle(HIDE_DIABLO_DIALOG,"game","隐藏破坏神模式提示","隐藏原厂破坏神模式提示与退出悬浮提示。"),
            EnhancementOption.toggle(HIDE_AWAKENING_TIP,"game","取消觉醒模式进入提示","隐藏切换到觉醒模式后的“已切换至高档位模式，设备的温度和耗电将显著增加”短提示。不改变性能模式和温控策略。需启用游戏悬浮窗作用域，首次更新后重启手机。"),
            EnhancementOption.toggle(HIDE_POWER_SAVING_TIP,"game","取消节能模式进入提示","隐藏游戏空间切换至低档位时的短提示。保留节能限制、模式切换和其他提醒。需启用游戏悬浮窗作用域，首次更新后重启手机。"),
            EnhancementOption.toggle(COLLAPSE_PANEL,"game","切换模式时保持游戏面板","切换破坏神模式或超境画质时，阻止随后的自动收起。"),
            EnhancementOption.toggle(REMEMBER_ACTIVE,"game","记住活跃模式","按游戏保留手动选择，退出游戏后不再清除。"),
            EnhancementOption.toggle(FREE_RECORD,"game","随心录制模式解限","在节能、破坏神模式下保留原厂随心录制入口。"),
            EnhancementOption.toggle(GAME_RATIO,"game","开放全部游戏画面比例","在原厂比例面板提供原始、4:3、16:9、21:9、32:9。"),
            EnhancementOption.toggle(HIGHLIGHTS,"game","开放游戏高光","解除原厂高光录制的性能模式限制。"),
            EnhancementOption.toggle(REDMAGIC_TIME,"game","红魔时刻模式解限","允许在节能和破坏神模式下手动使用，并保留原厂开关选择。")
        );
    }
    private GameOptions() { }
}
