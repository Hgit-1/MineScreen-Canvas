# JR 东日本风格车内 LCD · 山手线

双击 [preview.html](preview.html) 即可离线预览。默认从 **JY24 大崎 → JY25 品川** 开始，使用 E235 系风格的日文顶栏和英文弧形线路图。画面由文字、矩形、椭圆和线段绘制，不依赖实拍图、官方字体或运营商图标。

![大崎站日英混排预览](preview-time-mixed.png)

## 页面与演示

- **弧形到站**：当前站、换乘列表、前方四站与累计分钟数。[日文](preview-time-ja.png) · [英文](preview-time-en.png)
- **逐站路线**：灰色已过区段、红色列车位置、前方到站时间和逐站换乘。顶栏预告下一站。[英文预览](preview-next-en.png)
- **全线总览**：日文和假名使用[双排布局](preview-overview-ja.png)，英文与日英混排使用[圆角环线](preview-overview-en.png)，站名竖排。两种版面都保留 30 站。
- **站台设施**：下一站的换乘信息、11 节车厢、检票口、楼梯、扶梯和电梯示意。[日文预览](preview-platform-ja.png)

选择当前站、随机起点或点击「下一站」，均可沿环线从 JY30 有乐町回到 JY01 东京。「轮播页面」每 5 秒切换一页；同时勾选「自动到站」时，完整轮播后再前进一站。只勾选「自动到站」则每 5 秒前进一站。

时间、换乘列表及站台设施是演示数据，不是实时运行信息。所有车站共用同一份示意站台，不能用于实际导航。

可用查询参数固定画面，`station` 表示当前站的 JY 编号，例如：

```text
preview.html?station=24&page=time&mode=mixed&static=1
preview.html?station=24&page=next&mode=english&static=1
preview.html?station=01&page=loop&mode=japanese&static=1
preview.html?station=30&page=loop&mode=kana&static=1
preview.html?station=24&page=platform&mode=japanese&static=1
```

## 直接使用游戏内置主题

在交通显示屏、车门 LCD、吊顶显示屏或车厢信息屏的交通编辑器底部，选择「JR 东日本」→ 版式 →「应用」或「保存并关闭」。这个入口与「墨尔本」并列，不需要浏览器或外部文件。「E235 自动」每 5 秒切换线路页面，列车到站时显示站台与编组。手动模式可点「填入示例」查看山手线；正常使用时显示手填字段或 Create 提供的站点。

## 可选：导入浏览器生成的固定页面

1. 在浏览器选择页面、语言和当前站，点击「导出当前页 JSON」。不同组合使用不同模板 ID，便于同时安装。
2. 在交通显示屏或三棱柱吊顶显示屏的交通编辑器中点击「导入 RMP / 模板 / JS」，选择导出的 JSON 并保存。也可以直接导入 `jr_east_lcd_generator.js`，使用默认的大崎站弧形页。
3. 交通显示屏使用手动模式；车门、吊顶显示屏使用交通模式。模板以 1280 × 720 为设计尺寸，按整张面板缩放，字号滑块不会单独放大站名或改变线路粗细。近距离可使用单块屏，若需远距离阅读换乘小字，建议使用 3 × 2 或更大的拼屏。

客户端识别 `scene_profile: "jr_east_lcd_v1"` 以及原有 JR 模板 ID。图元按声明顺序合成为一张抗锯齿纹理，优先使用系统日文字体，不下载字体。缺少所需字形时回退到 Minecraft 字体。旧版已导入场景可继续显示；要获得新版长站名分行及弧线收尾，请重新导入。

**外部文件导入的是单页场景，不会自动轮播，内置 E235 自动不受此限制。** JS 只在导入时执行。顶栏站名通过 `${current}` 或 `${next}` 绑定；站号、线路、换乘和时间在生成时确定。若要更换整页，请重新导出对应车站的场景。

## 本地服务端与验证

在本目录运行 `node server_demo.js`，再点击预览页的「连接本地服务端」。服务仅监听 `127.0.0.1:8765`，提供 `/health`、`/template` 和 `/state`，使用 Node.js 内置模块，无需 npm。服务端每 5 秒切换页面和语言，每四页推进一站。手动选择页面、语言或车站会恢复本地演示。此服务不会修改 Minecraft 世界中的展示板。

在本目录运行 `node simulation_test.js`，检查 30 站、四种页面和四种语言组合，以及图元数量、坐标范围和环线回绕。要验证导入沙箱，在仓库根目录运行：

```sh
./gradlew trafficImportTest -PtrafficScriptProbeSource="$PWD/examples/traffic_templates/jr_east_lcd/jr_east_lcd_generator.js"
```
