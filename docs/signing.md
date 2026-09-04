# 签名配置

签名材料**绝不入库**。`.gitignore` 已排除 `*.keystore` / `*.jks` / `signing.env`。

## 首次配置

```bash
# 1. 生成密钥（口令用随机串，别用能记住的）
PASS=$(head -c 24 /dev/urandom | base64 | tr -d '/+=' | head -c 24)
keytool -genkeypair -v -keystore aplm-dl-2.keystore \
  -alias aplmdl -keyalg RSA -keysize 4096 -validity 10000 \
  -storepass "$PASS" -keypass "$PASS" \
  -dname "CN=aplm-dl, OU=aplm123, O=aplm123, L=NA, ST=NA, C=NA"

# 2. 写入 signing.env（build.sh 会读它）
cat > signing.env <<EOF
APLM_KEYSTORE=aplm-dl-2.keystore
APLM_KEY_ALIAS=aplmdl
APLM_STORE_PASS=$PASS
APLM_KEY_PASS=$PASS
EOF
chmod 600 signing.env
```

`build.sh` 找不到 `signing.env` 会直接退出，不会退回弱口令。

## 备份

`aplm-dl-2.keystore` 和 `signing.env` 丢了就再也无法给已发布版本出更新（Android 不允许换签名覆盖安装）。
离线备份，不要放进任何 Git 仓库、云盘公开目录或聊天记录。

## 密钥轮换记录

| 日期 | 密钥 | SHA-256 | 状态 |
|---|---|---|---|
| 2026-09-02 | aplm-dl.keystore | `FB:3C:F6:5D:E8:CD:6C:1C:4B:5D:63:1D:A0:C8:E3:1E:26:CB:8D:F0:9D:24:4C:9D:73:F2:E4:70:48:28:2D:13` | **已废弃** —— 连同明文口令误提交至 public 仓库 commit `2fd03fa`，视为永久泄露 |
| 2026-09-04 | aplm-dl-2.keystore | `7E:61:FF:A7:BC:75:B7:67:54:5F:5B:74:6F:7D:E5:DB:4F:AB:60:36:D3:CA:9D:D7:AB:AA:1D:55:DA:D0:F8:20` | 在用 |

## 旧密钥泄露的处置

已发生的事：`aplm-dl.keystore` 与口令 `aplmdl123` 同时进入 public 仓库约 8 小时。

重写 Git 历史**不构成补救**：GitHub 对 unreachable blob 仍保留一段时间，且已有 clone 无法回收。
所以旧密钥按永久失效处理，v0.9.0 起改用新密钥。

对用户的影响：Android 不允许不同签名覆盖安装，从 v0.8.0 或更早版本升级需先卸载。
插眼数据存在宿主私有目录（`Picks` 用宿主 Context），卸载模块不受影响；
但 LSPosed 里的作用域勾选需要重设。
