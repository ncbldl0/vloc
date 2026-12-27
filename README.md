# 虚拟定位 · 企业微信 / 钉钉（LSPosed 模块）

一个跑在 **root + LSPosed** 环境下的打卡虚拟定位模块：只勾选作用域后，在 **企业微信（`com.tencent.wework`）** 和 **钉钉（`com.alibaba.android.rimet`）** 进程里把系统定位、定位 SDK、NMEA 原始语句、基站 / WiFi 指纹全部替换成你配置的坐标（**GCJ-02**）。按理说也适用于微信等使用系统定位 / 腾讯定位 SDK 的平台，但未验证。

界面是苹果「液态玻璃」风格，纯代码搭 UI、不依赖 AndroidX，所有交互走解析解弹簧动画。

- 最新 APK 见 [Releases](../../releases)
- 包名：`com.ncbldl.vloc`，当前版本 1.0.0
- 坐标一律使用 **GCJ-02**（高德 / 腾讯 / 钉钉 / 企业微信的坐标系）

## 功能

- **假坐标下发**：手动填写、粘贴剪贴板、WGS84→GCJ02 / BD09→GCJ02 转换、一键「写入当前位置」（读本机真实 GPS 转 GCJ-02）
- **坐标实时生效**：模块 App 点保存后向目标进程广播配置，正在运行的企业微信 / 钉钉立刻用新坐标；没在运行时下次启动会主动拉取最新配置
- **多层 hook**：`android.location.Location`、`LocationManager` 全量方法、高德 / 腾讯定位 SDK、NMEA、基站、WiFi 指纹、Root / Xposed 检测对抗
- **冗余反检测**：`isMock` / `isFromMockProvider` 恒为 false、`mock` provider 不出现、`Settings` 里 `mock_location` 等键压成 0、AppOps 查 mock 返回错误、隐藏 su / Magisk / LSPosed 痕迹与包名
- **可选 WiFi 伪造**：公司要求连办公 WiFi 打卡时，返回指定 SSID / BSSID 并伪造一条扫描结果；不开时清空扫描结果、抹掉 SSID / BSSID / MAC，防止拿 WiFi 指纹反查真实位置

## 安装与使用

1. 手机已有 root（KernelSU / Magisk）和 LSPosed。建议同时开 Shamiko / 隐藏 Root 列表，把企业微信、钉钉（以及要用的微信等）加进隐藏列表。
2. 安装 `vloc-1.0.0.apk`。
3. 打开 LSPosed 管理器 → 模块 → 找到「虚拟定位」→ 启用 → 勾选作用域：**企业微信**、**钉钉**（没装钉钉可以只勾企业微信）。要用微信等其它应用就手动把那个 App 也勾进作用域（未验证）。
4. 打开「虚拟定位」App：
   - 打开「启用虚拟定位」总开关；
   - 填纬度和经度（GCJ-02）。点「打开高德坐标拾取器」去 `lbs.amap.com/tools/picker` 取点；手机 GPS 的 WGS84 坐标点 `WGS84→GCJ02`，百度坐标点 `BD09→GCJ02`；也可以复制「纬度,经度」后点「粘贴坐标」；
   - 精度填 10~30 米比较自然，海拔随便；
   - 「生效应用」里勾企业微信 / 钉钉 / 微信等其他应用；「隐藏 Root / Xposed 检测」默认开；
   - 需要打卡 WiFi 时打开「伪造办公 WiFi」并填 SSID、BSSID；
   - 点「保存配置」。
5. **强行停止** 企业微信 / 钉钉（设置 → 应用 → 强行停止），再重新打开，进入打卡页即可看到位置已变。微信同理（未验证）。
6. 日志：LSPosed 管理器 → 日志，过滤 `vloc`。

## 实现原理

### 入口：`app/src/com/ncbldl/vloc/HookEntry.java`

LSPosed 按 `app/assets/xposed_init` 加载 `com.ncbldl.vloc.HookEntry`，它实现 `IXposedHookLoadPackage`，对 LSPosed 作用域里的任意应用都走同一套流程（跳过 `android` 系统进程和模块自己）：企业微信、钉钉按各自开关判断，微信及其他手动勾选作用域的应用由「微信等其他应用」开关控制。模块本身不检测、不限制目标包名，只要你在 LSPosed 里把某个 App 勾进作用域，它就会拿到同一套定位 hook。hook `android.app.Application.attach(Context)`，在 `afterHookedMethod` 里拿到 `Context` 和 `ClassLoader`：

1. 读配置：`Config.loadFromCache(ctx)`（上次落盘的 `files/vloc_cfg.txt`）→ 失败则 `Config.loadFromHook(ctx)`（ContentProvider → XSharedPreferences）；
2. `registerConfigReceiver(ctx)`：动态注册 `com.ncbldl.vloc.CONFIG` 广播，收到后用 `sCfg.copyFrom(nc)` 原地改同一个 `Config` 对象——所有 hook 闭包持有的就是这个引用，所以坐标立即生效；同时写回 `vloc_cfg.txt`；
3. `requestFreshConfig(ctx)`：向 `com.ncbldl.vloc` 发 `com.ncbldl.vloc.PULL` 广播（带 `pkg`），让模块 App 把最新配置广播回来。解决「保存时目标 App 没在跑、只读到旧缓存」的问题；
4. 如果 `cfg.enabled` 且该应用在生效范围里，依次安装各层 hook（每层单独 try/catch，互不影响）。

### 配置同步通道

| 方向 | 载体 |
| --- | --- |
| 模块 App → 磁盘 | `Config.saveLocal()`：同步写 `files/vloc_ui.txt`（`key=value`，带 `fsync`），SharedPreferences 留一份 |
| 模块 App → 运行中的目标进程 | `MainActivity.sendConfigBroadcast()` 发 `com.ncbldl.vloc.CONFIG`（`setPackage` 定向），`HookEntry` 里的接收器改内存配置并落盘 |
| 目标进程 → 模块 App（拉最新） | `HookEntry.requestFreshConfig()` 发 `com.ncbldl.vloc.PULL`，模块里的 `ConfigPushReceiver` 收到后 `Config.loadLocal()` + 广播 `CONFIG` 回去 |
| 目标进程冷启动读配置 | `Config.loadFromCache()` 读 `files/vloc_cfg.txt`；没有则走 `ConfigProvider`（`content://com.ncbldl.vloc.config`，`call("get")` 返回 Bundle），再退回 `XSharedPreferences` |

### 1) 系统定位：`LocationHook.java`

- `android.location.Location`：hook 两个构造器、8 个 setter（`setLatitude/setLongitude/setAccuracy/setAltitude/setSpeed/setBearing/setTime/setElapsedRealtimeNanos`）以及全部 getter。getter 直接 `setResult` 假值：经纬度/精度/海拔来自配置，速度、方向恒 0，时间用当前时间（避免被判过期），`getProvider()` 恒 `"gps"`，`isFromMockProvider()` / `isMock()` 恒 false，`hasAccuracy/hasAltitude` 恒 true、`hasSpeed/hasBearing` 恒 false。setter / 构造器里用 `ThreadLocal APPLYING` 阻断递归，确保字段本身也是假值，不只在出口改。
- `LocationManager`：
  - `isProviderEnabled`：`mock` 返回 false，`gps/network/fused/passive` 返回 true；`isLocationEnabled` 恒 true；
  - `getLastKnownLocation`：有结果就 `applyFake`，没有就返回新造的假 `Location`；hidden 的 `getLastLocation()` 直接 `before` 注入假 Location；
  - `getCurrentLocation`（API 30+）：遍历参数里的 `Consumer` / `LocationListener`，立刻喂一发假 Location 并 `setResult(null)`；
  - `requestLocationUpdates` / `requestSingleUpdate`：注册时立刻回调一次 `onLocationChanged(fake)`，首帧就是目标点；
  - `getProviders` / `getAllProviders`：列表里删 `mock`、补 `gps`；`getBestProvider` 恒 `"gps"`；
  - `getGpsStatus`：反射调 `GpsStatus.setStatus(...)` 写入 6 颗假卫星（PRN / 信噪比 / 仰角 / 方位角）；`addGpsStatusListener` 注册后主动回调 `STARTED(1)`、`FIRST_FIX(3)`；
  - `registerGnssMeasurementsCallback` / `registerGnssNavigationMessageCallback`：返回 false，拒绝原始观测值（否则卫星数据对不上）；
  - 回调传输层 `LocationManager$LocationListenerTransport` / `$ListenerTransport` 的 `onLocationChanged`：参数里的 `Location` 或 `List<Location>` 原位 `applyFake`，覆盖系统后续推来的真实位置。

### 2) 定位 SDK：`SdkHook.java`

- **高德（钉钉 / 很多 App 用）**：`com.amap.api.location.AMapLocation` 的 `getLatitude/getLongitude/getAccuracy/getAltitude/getSpeed/getBearing/getTime/getProvider` 全部覆盖，`getErrorCode()` 恒 0、`getErrorInfo()` 恒 `"success"`、`getLocationType()` 恒 1（GPS）、`getSatellites()` 恒 8、`isMock()` 恒 false、`setMock(boolean)` 强制改成 false；`AMapLocationClient.getLastKnownLocation` 返回 null（逼它走新定位），`setLocationListener` 把监听器包成动态代理。
- **钉钉业务层**：`com.alibaba.android.dingtalkbase.amap.LocationProxy.onLocationChanged` 入口拷假坐标；`com.alibaba.android.rimet.model.DtLocation.fromAMapLocation/fromLocation` 工厂出口拷贝假坐标，`isFromMock/isFromMockProvider/isMock` 恒 false；`com.alibaba.android.rimet.LocationService` 里所有参数含「带 `onGetLocation` 的接口」的方法，监听器一律包代理。
- **腾讯定位（企业微信）**：`com.tencent.map.geolocation.sapp.TencentLocationManager` / `TencentLocationManager` 的「注册监听器」和「返回 TencentLocation」的方法都 hook：监听器包代理，返回值对象改写；实现类候选 `TencentLocation_sapp` / `TencentLocationImpl` 等多个混淆类名逐个尝试，getter 全覆盖，并把逆地理字段写死成配置示例地址（省/市/区/街道/门牌/`getAddress` / `getName`），`isMock()` 恒 false；注册监听器后还会拿 SDK 缓存位置立刻回调一次（`tryPushCached`），首帧即目标点。
- **动态发现 + 动态代理**：
  - `wrapListener(real, itf, cfg)`：`Proxy.newProxyInstance` 包一层，回调参数里凡是类名含 `Location` 且不是 `Request/Listener/Option/Client` 的对象，先 `ensureLocationImplHooked` 再 `patchLocationObject`；
  - `patchLocationObject`：`android.location.Location` 走 `applyFake`；其它对象先试 `setLatitude/setLongitude/setAccuracy/setProvider/setMock`，失败就按字段名（`latitude/mLatitude/lat/a/c/f/h`、`longitude/mLongitude/lng/lon/b/d/g/i`）反射写字段；
  - `armLazyTrigger`：hook `ClassLoader.loadClass`，企业微信壳 / 动态容器里 `com.tencent.map.geolocation*` 类晚加载时补装 hook；`ensureLocationImplHooked` 对运行期才出现的、带无参 `getLatitude()` 的类现场补 hook。

### 3) 原始 NMEA：`NmeaHook.java` + `NmeaRewriter.java`

`LocationManager.addNmeaListener` 把 `OnNmeaMessageListener` / `GpsStatus.NmeaListener` 包成代理（`WeakHashMap` 缓存，`removeNmeaListener` 时还原），回调里的句子交给 `NmeaRewriter.rewrite`：把 `$--GGA` / `$--RMC` / `$--GLL` 的度分格式经纬度换成假坐标（先 `CoordUtil.gcj02ToWgs84` 迭代反算成 WGS-84），修正 N/S、E/W、`fix=1`、卫星数，并重算 `*XX` 校验和。防止「NMEA 原始数据和定位结果对不上」。

### 4) 基站：`TelephonyHook.java`

`TelephonyManager.getCellLocation()` 返回 null，`getAllCellInfo()` / `getNeighboringCellInfo()` 返回空列表，`PhoneStateListener.onCellInfoChanged` / `onCellLocationChanged` 置空——定位 SDK 拿不到基站，只能回退到（已被改过的）系统 Location，也避免基站位置与假 GPS 冲突。

### 5) 检测对抗：`DetectHook.java`

| 检测面 | 处理 |
| --- | --- |
| `Settings.Global/Secure/System` 的 `getInt/getLong/getFloat/getString` | `mock_location`、`adb_enabled`、`adb_enabled_transit`、`adb_wifi_enabled`、`development_settings_enabled`、`development_settings_enabled_transit`、`developer_options_enabled` 一律返回 0 / `"0"` |
| `AppOpsManager` `checkOp/checkOpNoThrow/unsafeCheckOp/noteOp/startOp/startOpNoThrow` | 查 `android:mock_location` 返回 `MODE_ERRORED` |
| `SystemProperties.get/getInt/getLong/getBoolean/read` | `ro.debuggable=0`、`ro.allow.mock.location=0`、`ro.secure=1`、`ro.adb.secure=1`、`init.svc.adbd=stopped`、`ro.build.tags=release-keys`、`ro.build.type=user`、`ro.kernel.qemu=0`、含 `adb` 的键返回 0、USB 状态 `none` |
| `Build.TAGS / TYPE / DEBUGGABLE` | 直接改静态字段为 `release-keys` / `user` / false |
| `Debug.isDebuggerConnected` / `waitingForDebugger` | false |
| `java.io.File` 的 `exists/isFile/isDirectory/canRead/canExecute` | 路径以 `/su` 结尾或含 `magisk/xposed/lsposed/superuser/supersu/kernelsu/zygisk/shamiko/riru/apatch/kernelpatch//data/adb` 返回 false |
| `Class.forName(String, boolean, ClassLoader)`、`ClassLoader.loadClass` | 前缀 `de.robv.android.xposed.`、`io.github.lsposed.`、`org.lsposed.`、`io.github.libxposed.` 抛 `ClassNotFoundException`。注意**不 hook 单参 `Class.forName(String)`**：它靠 `Reflection.getCallerClass()` 推调用方 ClassLoader，被 hook 后 caller 变成框架类，企业微信启动时 androidx.startup 会 CNFE 闪退 |
| `PackageManager` 的 `getInstalledPackages/getInstalledApplications/getPackageInfo/getApplicationInfo` | 列表里过滤、查询时抛 `NameNotFoundException`：LSPosed 管理器、Magisk、KernelSU、SuperSU、Substrate、`com.ncbldl.vloc` 等 |
| `Runtime.exec` / `ProcessBuilder.start` | 命令里出现 `su` 相关 token 直接抛 `IOException("Permission denied")` |
| `ActivityManager.getRunningAppProcesses` | 过滤上述敏感包的进程 |

### 6) WiFi 指纹：`WifiHook.java`

- 不开「伪造办公 WiFi」：`WifiInfo.getSSID()` 恒 `"<unknown ssid>"`，`getBSSID()` / `getMacAddress()` 恒 `02:00:00:00:00:00`，`WifiManager.getScanResults()` 返回空列表——清掉 WiFi 指纹，防止拿去反查真实位置。
- 开了：`getSSID()` / `getBSSID()` 返回填的值（SSID 按 Android 约定带双引号），`getHiddenSSID()` false；`isWifiEnabled()` true、`getWifiState()` 恒 `WIFI_STATE_ENABLED`；`getScanResults()` 伪造一条办公 AP 的 `ScanResult`（SSID、BSSID、`[WPA2-PSK-CCMP][ESS]`、2437MHz、-52dBm）；没连 WiFi 时 `getConnectionInfo()` 返回 null 会造一个假 `WifiInfo` 顶上。

### 7) 坐标系：`CoordUtil.java`

- `wgs84ToGcj02`：标准火星坐标偏移公式（克拉索夫斯基椭球 `A=6378245.0`、`EE=0.00669342162296594323`），境外坐标原样返回；
- `bd09ToGcj02`：百度坐标反算；
- `gcj02ToWgs84`：迭代 3 次逼近，给 NMEA 改写用。

### 8) 界面（液态玻璃）

`MainActivity` 纯代码搭 UI（无 XML layout），只用系统 `android.widget` / `android.graphics`：

- `LiquidBackground`：竖向柔和渐变 + 5 团蓝/青/绿径向渐变光斑，Android 12+ 用 `RenderEffect.createBlurEffect` 做真实高斯模糊；
- `GlassCard`：`GradientDrawable` 三段半透明白渐变 + 细白描边 + `elevation` 投影；
- `GlassBtn` 系列：`GlassButton` 胶囊按钮（主按钮绿色渐变，按下弹簧缩放到 0.965）；`GlassEditText` 圆角玻璃输入框，聚焦描边变绿；`IosSwitch` iOS 风格开关，切换走 `ArgbEvaluator` + 弹簧；
- `SpringInterpolator`：解析解弹簧曲线，默认阻尼比 ζ=1（临界阻尼、无过冲）、ω=8，欠阻尼时带正弦回弹，t=1 归一化到 1；
- 沉浸式 edge-to-edge：`setDecorFitsSystemWindows(false)`（Android 11+）或 `SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | LAYOUT_HIDE_NAVIGATION`，状态栏 / 导航栏透明 + 浅色图标，`ScrollView.setOnApplyWindowInsetsListener` 把 `systemBars() | displayCutout()` insets 加到 padding 上。

## 构建

`build.sh` 在设备本机的 Ubuntu 容器（aarch64）里直接出包，不依赖 Android Studio / Gradle：

- 编译器：JDK 17（`/usr/lib/jvm/java-17-openjdk-arm64`）
- 资源：系统 `aapt2`、`zipalign`、`apksigner`
- 依赖放在 `tools/`（不入库，自己下载）：
  - `tools/android-34/android-34-ext12/android.jar`（Android API 34 平台包，来自 platform-34.zip）
  - `tools/api-82.jar`（Xposed API 82，来自 `https://api.xposed.info/`）
  - `tools/r8.jar`（含 D8，Maven `com.android.tools:r8`）
- 流程：`aapt2 compile` 编译 `app/res` → `aapt2 link` 生成 `R.java` 与基础 APK → `javac -source 8 -target 8`（`-bootclasspath android.jar:api-82.jar`）→ `D8` 转 `classes.dex` → Python `zipfile` 写进 APK → `zipalign -f 4` → `apksigner sign`（`keystore.jks` 不存在时自动生成，口令 `android`、别名 `vloc`）→ `apksigner verify`
- 运行：`bash build.sh` → 生成 `vloc-1.0.0.apk`

## 目录

```
vloc/
├── build.sh                         # 一键构建脚本
├── keystore.jks                     # 签名密钥（口令 android，别名 vloc）
├── app/
│   ├── AndroidManifest.xml          # xposedmodule / xposedminversion=82 / xposedscope / 广播接收器 / ContentProvider
│   ├── assets/xposed_init           # com.ncbldl.vloc.HookEntry
│   ├── res/values/arrays.xml        # xposed_scope：企业微信、钉钉、微信
│   ├── res/values/strings.xml
│   ├── res/mipmap-*/ic_launcher.png
│   └── src/com/ncbldl/vloc/
│       ├── HookEntry.java           # LSPosed 入口、配置接收与拉取
│       ├── Config.java              # 配置模型、磁盘缓存、ContentProvider / XSharedPreferences 读取
│       ├── ConfigProvider.java      # content://com.ncbldl.vloc.config
│       ├── ConfigPushReceiver.java  # 收到任意目标进程的 PULL 把最新配置广播回去
│       ├── LocationHook.java        # 系统 Location / LocationManager
│       ├── SdkHook.java             # 高德 / 钉钉 / 腾讯定位 SDK
│       ├── NmeaHook.java            # NMEA 监听器代理
│       ├── NmeaRewriter.java        # GGA / RMC / GLL 改写 + 校验和
│       ├── TelephonyHook.java       # 基站信息掐断
│       ├── DetectHook.java          # Root / Xposed / 模拟位置检测对抗
│       ├── WifiHook.java            # WiFi 指纹清洗 / 伪造
│       ├── CoordUtil.java           # WGS84 / GCJ02 / BD09 转换
│       └── MainActivity.java + GlassCard / GlassButton / GlassEditText / IosSwitch / LiquidBackground / SpringInterpolator
└── tools/                           # 构建依赖（.gitignore，自行下载）
```

## 已验证环境与已知边界

- 验证环境：Android 17 + LSPosed 2.2.2 + 企业微信；模块只改运行时返回值，不动目标 APK，不影响其签名校验。
- 微信等其他应用未验证：代码不区分包名，勾进作用域就会装 hook，但微信有自己的加固和反作弊检测，是否生效取决于它的定位实现与检测强度；钉钉同样未在本机实测。
- 模块自身不做任何“检测别的软件”的动作，不会因为目标不是企业微信/钉钉就拒绝生效；只有作用域没勾、总开关/对应开关没开、或目标 App 没被强停重启才会看不到效果。
- Android 17 上 `AppOpsManager` 的 4 参数 `unsafeCheckOp / noteOp / startOp / startOpNoThrow` 不存在，hook 会报 `NoSuchMethodError` 并跳过（日志里有记录，不影响其它层）。
- 钉钉未在本机实测，按包名 `com.alibaba.android.rimet` 写好作用域和 SDK hook，装钉钉后勾选即可。
- 「隐藏 Root / Xposed 检测」是 Java 层过滤，原生层 / `/proc/self/maps` 的检测主要靠 Shamiko / DenyList。
- 打卡成功与否取决于服务端策略：坐标落在考勤范围内、精度合理即可；要求连办公 WiFi 时用「伪造办公 WiFi」；要求拍照、蓝牙信标或更严格的活体检测不在本模块范围。
- 坐标必须是 GCJ-02。直接把 WGS84 填进来会偏 300~600 米。

## 免责声明

本项目仅用于**个人学习 Android Hook / Xposed 框架原理、逆向分析与坐标系统转换**等技术研究，以及在自己拥有或已获明确授权的设备、账号上进行测试。

- 使用者应自行确认所在地区法律法规以及所在单位的考勤规章制度；因使用、修改或分发本项目产生的任何后果（包括但不限于考勤记录、劳动纠纷、账号封禁、设备损坏、数据丢失、法律责任）均由使用者自行承担，作者不对其承担任何直接或间接责任。
- 本项目按「现状」提供，不附带任何明示或暗示的担保，包括但不限于适销性、特定用途适用性和不侵权。
- 请勿将本项目用于伪造考勤、欺骗他人、规避合同义务或其他违法违规用途。下载、安装、使用即视为已阅读并同意上述内容；不同意请立即删除。
- 本项目与腾讯（企业微信）、阿里巴巴（钉钉）、高德、LSPosed、Magisk、KernelSU 等任何厂商或项目均无关联。

[![](https://img.shields.io/badge/powered_by-dsh-4D6BFE?style=flat-square&logo=deepseek&logoColor=white)](https://github.com/deepseek-ai/deepseek-harness)
