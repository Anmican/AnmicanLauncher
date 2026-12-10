# Anmican 图标设计

[SVG 源文件](icon.svg) 保留蓝色背景、左侧亮面和右侧暗面。[完整图标 PNG](icon.png) 为 1024 × 1024 像素，可直接用于展示。

Android 启动图标使用 [自适应图标资源](../../app/src/main/res/mipmap-anydpi/ic_launcher.xml)。背景和山峰分别使用矢量图层，单色图层供系统着色。前景和单色图层在画布中心缩放至 72%，为桌面遮罩留出空间。修改 SVG 后需同步对应的 Android 图层。

在仓库根目录运行以下命令可重新导出展示图。

```sh
inkscape design/icons/icon.svg --export-filename=design/icons/icon.png -w 1024 -h 1024
```
