/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.overlay

import java.util.Locale

internal object Messages {
    // Resolve on access so existing screens and background tasks can follow locale changes.
    private val chinese get() = Locale.getDefault().language == "zh"

    val leftLabel: String get() =
        if (chinese) "左"
        else "L"

    val rightLabel: String get() =
        if (chinese) "右"
        else "R"

    val floatingMouse: String get() =
        if (chinese) "悬浮鼠标"
        else "Floating mouse"

    val worksSave: String get() =
        if (chinese) "可以打开，保存"
        else "Works, save"

    val close: String get() =
        if (chinese) "关闭"
        else "Close"

    val newCallback: String get() =
        if (chinese) "新版回调"
        else "New callback"

    val legacyBackKey: String get() =
        if (chinese) "传统返回键"
        else "Legacy Back key"

    val useLegacyBack: String get() =
        if (chinese) "改用传统返回键"
        else "Use legacy Back"

    val useNewCallback: String get() =
        if (chinese) "改用新版回调"
        else "Use new callback"

    fun backReceived(value: Any?): String =
        if (chinese) "已收到返回触发（$value）"
        else "Back received ($value)"

    fun testBackMapping(value: Any?): String =
        if (chinese) "返回键映射测试（$value）"
        else "Test Back mapping ($value)"

    val backTestSuccess: String get() =
        if (chinese) "如果游戏已弹出暂停菜单，说明当前模式可用，点保存即可。"
        else "If the pause menu opened, tap Save to keep this mode."

    val backTestInstructions: String get() =
        if (chinese) "请按系统返回键或手势：能打开暂停菜单就点保存；无反应则切换模式再试。"
        else "Press Back or use the back gesture. Save if the pause menu opens. Otherwise switch modes and retry."

    val toggleKeyboard: String get() =
        if (chinese) "软键盘开关"
        else "Toggle keyboard"

    val quickStartMenus: String get() =
        if (chinese) "首次上手 · 菜单操作"
        else "Quick start · Menus"

    val welcomeToAnmicanLauncher: String get() =
        if (chinese) "欢迎使用 Anmican 启动器"
        else "Welcome to Anmican Launcher"

    val menuIntroduction: String get() =
        if (chinese) "游戏正在后台加载，先花几秒了解菜单与背包的触控手势："
        else "While the game loads, try these menu and inventory gestures."

    val tap: String get() =
        if (chinese) "单指轻点"
        else "Tap"

    val tapMenu: String get() =
        if (chinese) "左键点击按钮、选项或物品"
        else "Left-click a button, option or item"

    val swipe: String get() =
        if (chinese) "单指滑动"
        else "Swipe"

    val dragMenu: String get() =
        if (chinese) "按住左键拖拽物品或调节滑块"
        else "Drag items or sliders with the left button"

    val longPress: String get() =
        if (chinese) "单指长按"
        else "Long press"

    val holdMenu: String get() =
        if (chinese) "右键操作（拆分物品等快捷功能）"
        else "Right-click to split stacks and more"

    val swipeVertical: String get() =
        if (chinese) "双指上下滑"
        else "Swipe up or down with two fingers"

    val scrollThroughModsWorldsOrSettings: String get() =
        if (chinese) "滚动模组列表、存档列表或设置项"
        else "Scroll through mods, worlds or settings"

    val keyboardHint: String get() =
        if (chinese) "提示：上方「键盘」按钮可随时呼出软键盘；「设置」按钮可调节灵敏度，也能随时重看手势说明。"
        else "Use Keyboard at the top to type. Open Settings to adjust sensitivity or review these gestures."

    val gotIt: String get() =
        if (chinese) "我知道了"
        else "Got it"

    val quickStartInGame: String get() =
        if (chinese) "首次上手 · 世界操作"
        else "Quick start · In game"

    val playingInAWorld: String get() =
        if (chinese) "进入世界！触控操作说明"
        else "Playing in a world"

    val worldIntroduction: String get() =
        if (chinese) "视角锁定模式下，屏幕手势与菜单中略有不同："
        else "Gestures change when the pointer is locked."

    val tapWorld: String get() =
        if (chinese) "右键：使用物品、放置方块、打开容器或交互"
        else "Right-click to use items, place blocks or interact"

    val lookAround: String get() =
        if (chinese) "转动角色视角"
        else "Look around"

    val holdWorld: String get() =
        if (chinese) "左键：持续挖掘或攻击（松手后停止）"
        else "Hold to mine or attack. Release to stop."

    val swipeSidewaysWithTwoFingers: String get() =
        if (chinese) "双指左右滑"
        else "Swipe sideways with two fingers"

    val switchHotbar: String get() =
        if (chinese) "切换快捷栏物品（也可直接点击底部快捷栏）"
        else "Switch hotbar slots or tap a slot directly"

    val miningHint: String get() =
        if (chinese) "提示：需要边移动边挖掘时，请配合左侧虚拟摇杆与右侧「左键」按钮，避免第二根手指落在空白处中断长按。"
        else "To mine while moving, use the left joystick and the LMB button. A second touch on empty space can interrupt a long press."

    val play: String get() =
        if (chinese) "开始游玩"
        else "Play"

    val touchSettings: String get() =
        if (chinese) "触控设置"
        else "Touch settings"

    val reset: String get() =
        if (chinese) "恢复默认"
        else "Reset"

    val lookSensitivity: String get() =
        if (chinese) "视角灵敏度"
        else "Look sensitivity"

    val sensitivityHint: String get() =
        if (chinese) "单指滑动转动视角的速度（默认 100%，随屏幕密度自适应）。"
        else "Swipe speed for looking around (default 100%, adjusted for display density)."

    val longPressDelay: String get() =
        if (chinese) "长按判定时长"
        else "Long press delay"

    val longPressHint: String get() =
        if (chinese) "游戏中长按挖掘、菜单中长按触发右键的时间（默认 300 ms）。"
        else "Hold to mine in game or right-click in menus (default 300 ms)."

    val scrollSpeed: String get() =
        if (chinese) "菜单滚动速度"
        else "Scroll speed"

    val scrollSpeedHint: String get() =
        if (chinese) "菜单中双指上下滑动列表的滚动速度（默认 100%）。"
        else "Two-finger vertical scrolling in menus (default 100%)."

    val worldGestures: String get() =
        if (chinese) "• 游戏中（视角锁定）：单指轻点＝右键使用/放置；单指滑动＝转视角；单指长按＝左键挖掘；双指左右滑＝切换快捷栏。"
        else "• In game: tap to use or place, swipe to look, hold to mine, or swipe sideways with two fingers to switch slots."

    val menuGestures: String get() =
        if (chinese) "• 菜单与背包：单指轻点＝左键点击；单指滑动＝左键拖拽；单指长按＝右键；双指上下滑＝滚动列表。"
        else "• Menus and inventory: tap to click, swipe to drag, hold to right-click, or scroll vertically with two fingers."

    val miningTip: String get() =
        if (chinese) "• 边走边挖请配合左侧摇杆或右侧「左键」按钮，避免第二根手指落在空白处打断长按。"
        else "• Use the joystick or LMB button to mine while moving. A second touch on empty space interrupts a long press."

    val gestures: String get() =
        if (chinese) "手势说明 ▾"
        else "Gestures ▾"

    val collapseGestures: String get() =
        if (chinese) "手势说明 ▴"
        else "Gestures ▴"

    val movementJoystick: String get() =
        if (chinese) "虚拟移动摇杆"
        else "Movement joystick"
}
