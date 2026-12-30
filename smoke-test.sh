#!/usr/bin/env bash
# 開発用の起動済みアプリへの非破壊スモークテスト。データを追加・削除しない。
set -euo pipefail
BASE="${1:-http://127.0.0.1:8080}"
case "$BASE" in http://127.0.0.1:*|http://localhost:*) ;; *) echo "ローカル開発環境専用です" >&2; exit 2;; esac
check() {
  local path="$1" expected="$2" actual
  actual=$(curl -s -o /dev/null -w '%{http_code}' "$BASE$path")
  [[ "$actual" = "$expected" ]] || { echo "FAIL $path: expected $expected got $actual"; exit 1; }
  echo "PASS $path"
}
check / 200
check /mods 200
check /guidelines 200
check /login 200
check /register 200
check /admin 302
check /admin/archive 302
check /admin/reports 302
check /mods/9223372036854775807 404
check /mods/9223372036854775807/download 404
echo "PASS: ローカルの公開ページ・認可の確認が完了しました。投稿、審査、削除、復元は mvn test を使用してください。"
