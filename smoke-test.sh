#!/usr/bin/env bash
# Minecraft MOD Hub スモークテスト (curl ベース)
# 使い方: ./smoke-test.sh [BASE_URL]  (既定: http://localhost:8080)
# アプリが起動している状態で実行すること。
set -u
BASE="${1:-http://localhost:8080}"
WORK="$(mktemp -d)"
PASS=0
FAIL=0

ok()   { PASS=$((PASS+1)); echo "PASS: $1"; }
fail() { FAIL=$((FAIL+1)); echo "FAIL: $1"; }
check() { # check <name> <condition-command...>
  local name="$1"; shift
  if "$@" >/dev/null 2>&1; then ok "$name"; else fail "$name"; fi
}

# ダミーファイルを作成する
python3 - "$WORK" <<'PY'
import sys, zipfile, base64
d = sys.argv[1]
with zipfile.ZipFile(f"{d}/dummy.jar", "w") as z:
    z.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nCreated-By: ModHub smoke test\n")
    z.writestr("dummy.txt", "hello modhub\n")
with zipfile.ZipFile(f"{d}/dummy2.jar", "w") as z:
    z.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nCreated-By: ModHub smoke test 2\n")
    z.writestr("dummy.txt", "second mod\n")
png = base64.b64decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==")
open(f"{d}/thumb.png", "wb").write(png)
PY

# CSRF トークンをフォームページから取得する
csrf() { # csrf <url> <cookie-jar>
  curl -s -c "$2" -b "$2" "$1" | grep -oP 'name="_csrf" value="\K[^"]+' | head -1
}

echo "== 1. トップ表示 =="
curl -s -o "$WORK/top.html" -w "%{http_code}" "$BASE/" > "$WORK/code"
check "トップが 200 を返す" test "$(cat "$WORK/code")" = "200"
check "トップに MOD一覧 が表示される" grep -q "MOD一覧" "$WORK/top.html"
check "未ログインで /admin はログインページへリダイレクトされる" \
  test "$(curl -s -o /dev/null -w "%{http_code}" "$BASE/admin")" = "302"

echo "== 2. ユーザー登録・ログイン =="
U_JAR="$WORK/user.jar"
CSRF=$(csrf "$BASE/register" "$U_JAR")
CODE=$(curl -s -o "$WORK/reg.html" -w "%{http_code}" -b "$U_JAR" -c "$U_JAR" \
  -F "_csrf=$CSRF" -F "username=testuser" -F "password=password123" -F "passwordConfirm=password123" \
  "$BASE/register")
check "登録がリダイレクトする (302)" test "$CODE" = "302"
CSRF=$(csrf "$BASE/login" "$U_JAR")
CODE=$(curl -s -o /dev/null -w "%{http_code}" -b "$U_JAR" -c "$U_JAR" \
  -F "_csrf=$CSRF" -F "username=testuser" -F "password=password123" "$BASE/login")
check "testuser でログインできる (302)" test "$CODE" = "302"
check "ログイン後に投稿フォームが表示できる" \
  test "$(curl -s -o /dev/null -w "%{http_code}" -b "$U_JAR" "$BASE/mods/new")" = "200"

echo "== 3. MOD投稿 =="
CSRF=$(csrf "$BASE/mods/new" "$U_JAR")
CODE=$(curl -s -o "$WORK/post.html" -w "%{http_code}" -b "$U_JAR" -c "$U_JAR" \
  -F "_csrf=$CSRF" -F "title=テストMOD" -F "description=スモークテスト用のMODです" \
  -F "versionId=1" -F "loaderId=2" \
  -F "jarFile=@$WORK/dummy.jar;type=application/java-archive" \
  -F "thumbnailFile=@$WORK/thumb.png;type=image/png" \
  "$BASE/mods")
check "投稿がリダイレクトする (302)" test "$CODE" = "302"
# 投稿したMODのIDは一覧 (作成日時降順) の先頭リンクから取得する
MOD_ID=$(curl -s "$BASE/" -b "$U_JAR" | grep -oP '/mods/\d+' | head -1 | grep -oP '\d+')
if [ -z "$MOD_ID" ]; then
  MOD_ID=$(curl -s "$BASE/mods" -b "$U_JAR" | grep -oP '/mods/\d+' | head -1 | grep -oP '\d+')
fi
echo "投稿したMODのID: $MOD_ID"
check "MOD詳細が表示される" test "$(curl -s -o "$WORK/detail.html" -w "%{http_code}" "$BASE/mods/$MOD_ID")" = "200"
check "詳細にタイトルが表示される" grep -q "テストMOD" "$WORK/detail.html"

echo "== 4. 重複投稿の抑止 =="
CSRF=$(csrf "$BASE/mods/new" "$U_JAR")
curl -s -o "$WORK/dup.html" -b "$U_JAR" -c "$U_JAR" \
  -F "_csrf=$CSRF" -F "title=テストMOD2" -F "description=x" \
  -F "jarFile=@$WORK/dummy.jar;type=application/java-archive" "$BASE/mods"
check "同じファイルの再投稿がエラー表示になる" grep -q "同じファイルが既に投稿されています" "$WORK/dup.html"

echo "== 5. ダウンロード =="
curl -s -o "$WORK/dl.jar" -w "%{http_code}" "$BASE/mods/$MOD_ID/download" > "$WORK/code"
check "ダウンロードが 200 を返す" test "$(cat "$WORK/code")" = "200"
check "ダウンロード内容が投稿した jar と一致する" cmp -s "$WORK/dl.jar" "$WORK/dummy.jar"

echo "== 6. 他人の編集は 403 =="
O_JAR="$WORK/other.jar"
CSRF=$(csrf "$BASE/register" "$O_JAR")
curl -s -o /dev/null -b "$O_JAR" -c "$O_JAR" \
  -F "_csrf=$CSRF" -F "username=otheruser" -F "password=password123" -F "passwordConfirm=password123" "$BASE/register"
CSRF=$(csrf "$BASE/login" "$O_JAR")
curl -s -o /dev/null -b "$O_JAR" -c "$O_JAR" \
  -F "_csrf=$CSRF" -F "username=otheruser" -F "password=password123" "$BASE/login"
CODE=$(curl -s -o "$WORK/forbidden.html" -w "%{http_code}" -b "$O_JAR" "$BASE/mods/$MOD_ID/edit")
check "他人のMOD編集画面は 403 になる" test "$CODE" = "403"

echo "== 7. 削除申請 → 管理者承認 =="
CSRF=$(csrf "$BASE/mods/$MOD_ID" "$U_JAR")
CODE=$(curl -s -o /dev/null -w "%{http_code}" -b "$U_JAR" -c "$U_JAR" \
  -F "_csrf=$CSRF" -F "reason=テストのため削除します" "$BASE/mods/$MOD_ID/delete-request")
check "削除申請が送信できる (302)" test "$CODE" = "302"
A_JAR="$WORK/admin.jar"
CSRF=$(csrf "$BASE/login" "$A_JAR")
CODE=$(curl -s -o /dev/null -w "%{http_code}" -b "$A_JAR" -c "$A_JAR" \
  -F "_csrf=$CSRF" -F "username=admin" -F "password=admin123" "$BASE/login")
check "管理者 admin でログインできる (302)" test "$CODE" = "302"
CODE=$(curl -s -o "$WORK/admin.html" -w "%{http_code}" -b "$A_JAR" "$BASE/admin")
check "管理者ダッシュボードが表示される" test "$CODE" = "200"
check "ダッシュボードに削除申請が表示される" grep -q "テストMOD" "$WORK/admin.html"
REQ_ID=$(grep -oP '/admin/deletion-requests/\K\d+(?=/approve)' "$WORK/admin.html" | head -1)
echo "削除申請ID: $REQ_ID"
CSRF=$(csrf "$BASE/admin" "$A_JAR")
CODE=$(curl -s -o /dev/null -w "%{http_code}" -b "$A_JAR" -c "$A_JAR" \
  -F "_csrf=$CSRF" "$BASE/admin/deletion-requests/$REQ_ID/approve")
check "管理者が承認できる (302)" test "$CODE" = "302"
sleep 1
CODE=$(curl -s -o /dev/null -w "%{http_code}" "$BASE/mods/$MOD_ID")
check "承認後にMOD詳細が 404 になる" test "$CODE" = "404"
CODE=$(curl -s -o /dev/null -w "%{http_code}" "$BASE/mods/$MOD_ID/download")
check "承認後にダウンロードも 404 になる" test "$CODE" = "404"

echo "== 8. 削除申請 → 管理者却下 =="
CSRF=$(csrf "$BASE/mods/new" "$U_JAR")
curl -s -o /dev/null -b "$U_JAR" -c "$U_JAR" \
  -F "_csrf=$CSRF" -F "title=却下テストMOD" -F "description=却下されるMOD" \
  -F "jarFile=@$WORK/dummy2.jar;type=application/java-archive" "$BASE/mods"
MOD2_ID=$(curl -s "$BASE/" -b "$U_JAR" | grep -oP '/mods/\d+' | head -1 | grep -oP '\d+')
echo "2件目のMODのID: $MOD2_ID"
CSRF=$(csrf "$BASE/mods/$MOD2_ID" "$U_JAR")
curl -s -o /dev/null -b "$U_JAR" -c "$U_JAR" \
  -F "_csrf=$CSRF" -F "reason=却下テスト" "$BASE/mods/$MOD2_ID/delete-request"
curl -s -o "$WORK/admin2.html" -b "$A_JAR" "$BASE/admin"
REQ2_ID=$(grep -oP '/admin/deletion-requests/\K\d+(?=/approve)' "$WORK/admin2.html" | head -1)
CSRF=$(csrf "$BASE/admin" "$A_JAR")
CODE=$(curl -s -o /dev/null -w "%{http_code}" -b "$A_JAR" -c "$A_JAR" \
  -F "_csrf=$CSRF" "$BASE/admin/deletion-requests/$REQ2_ID/reject")
check "管理者が却下できる (302)" test "$CODE" = "302"
CODE=$(curl -s -o "$WORK/detail2.html" -w "%{http_code}" "$BASE/mods/$MOD2_ID")
check "却下後にMODが残っている (200)" test "$CODE" = "200"
check "却下後にMODタイトルが表示される" grep -q "却下テストMOD" "$WORK/detail2.html"

echo
echo "結果: PASS=$PASS FAIL=$FAIL"
rm -rf "$WORK"
[ "$FAIL" -eq 0 ]
