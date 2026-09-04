# 签名配置

签名材料一律不入库，`.gitignore` 已排除 `keystore/`、`*.jks`、`signing.properties`。

## 配置方式

`build.sh` 从仓库根目录的 `signing.properties` 读取签名参数，缺失即退出，
不会退回任何内置口令。

```bash
mkdir -p keystore
PASS=$(head -c 32 /dev/urandom | base64 | tr -d '/+=' | head -c 32)
keytool -genkeypair -v -keystore keystore/release.jks \
  -alias aplm-dl -keyalg RSA -keysize 4096 -validity 10000 \
  -storepass "$PASS" -keypass "$PASS" \
  -dname "CN=aplm-dl, OU=aplm123, O=aplm123, L=NA, ST=NA, C=NA"

cat > signing.properties <<EOF
STORE_FILE=keystore/release.jks
STORE_PASS=$PASS
KEY_ALIAS=aplm-dl
KEY_PASS=$PASS
EOF
chmod 600 signing.properties
```

口令只存在于 `signing.properties`（模式 600）。**不要**把它贴进聊天、
issue、CI 日志或任何会被记录的地方 —— 这次泄露就是这么发生的。

## 备份

`keystore/release.jks` + `signing.properties` 丢失后，无法再为已安装用户提供
可覆盖升级的版本（Android 拒绝不同签名覆盖安装）。请离线备份，
不要放进 Git 仓库、公开云盘目录或聊天记录。

## 密钥轮换记录

| 生成日期 | 文件 | SHA-256 | 状态 |
|---|---|---|---|
| 2026-09-02 | aplm-dl.keystore | `FB:3C:F6:5D:...:2D:13` | **已销毁** —— 连同明文口令 commit 到 public 仓库 `2fd03fa` |
| 2026-09-04 18:27 | keystore/release.jks（第一次） | 未记录 | **已销毁** —— 口令随 `signing.properties` 一并进入索引 |
| 2026-09-04 18:32 | keystore/release.jks（在用） | `31:F3:30:6F:66:C0:94:52:91:6B:6C:80:1A:07:D2:33:1E:AD:F9:FA:CD:C8:0F:87:34:D9:4D:9E:DB:15:40:1A` | 在用 |

## v0.8.0 及更早版本签名已失效

事件：`aplm-dl.keystore` 与明文口令 `aplmdl123` 同时进入 public 仓库
（commit `2fd03fa`，暴露约 8 小时，仓库 public）。

重写 Git 历史**不构成补救**。GitHub 对失去引用的 blob 仍保留一段时间，
知道 SHA 即可访问；已存在的 clone、CI 缓存、第三方镜像无法回收。
因此旧密钥按永久失效处理，不再用于任何构建。

### 对用户的影响

v0.9.0 起使用新密钥。从 v0.8.0 或更早版本升级需先卸载再安装 ——
Android 不允许不同签名覆盖安装。

插眼数据存放在各宿主的私有目录（`Picks` 用宿主 Context 建库），
卸载模块不会删除；但 LSPosed 中的作用域勾选需要重新设置。

### 已废弃版本

v0.1.0 ~ v0.8.0 与 test-v0.1.1 ~ test-v0.1.5 均由已泄露密钥签名。
任何人都能用该密钥签出冒充版本，故这些 Release 不应再作为可信来源分发。
