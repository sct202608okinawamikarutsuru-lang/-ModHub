#!/usr/bin/env bash
# アプリ停止中のみ実行。認証情報は権限600のMySQLクライアント設定ファイルで渡す。
set -euo pipefail
umask 077
if [[ "${1:-}" != "--app-stopped" ]]; then
  echo "アプリを停止し、更新処理がないことを確認してから --app-stopped を指定してください。" >&2
  exit 2
fi
: "${DB_NAME:?DB_NAME required}"
: "${MYSQL_DEFAULTS_FILE:?MYSQL_DEFAULTS_FILE required}"
: "${STORAGE_DIR:?STORAGE_DIR required}"
: "${BACKUP_DIR:?BACKUP_DIR required}"
[[ "$DB_NAME" =~ ^[a-zA-Z0-9_]+$ ]] || { echo "Invalid DB_NAME" >&2; exit 2; }
[[ -d "$STORAGE_DIR" && -r "$MYSQL_DEFAULTS_FILE" ]] || { echo "Missing storage or DB config" >&2; exit 2; }
mkdir -p -- "$BACKUP_DIR"
storage=$(realpath -- "$STORAGE_DIR")
backup=$(realpath -- "$BACKUP_DIR")
[[ "$storage" != "/" && "$backup" != "/" && "$backup" != "$storage" && "$backup" != "$storage/"* ]] || {
  echo "バックアップ先はストレージ外の専用ディレクトリを指定してください。" >&2; exit 2;
}
exec 9>"$backup/.backup.lock"
flock -n 9 || { echo "Backup already running" >&2; exit 1; }
work=$(mktemp -d "$backup/.incomplete.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
stamp=$(date -u +%Y%m%dT%H%M%SZ)
destination="$backup/modhub-$stamp"
[[ ! -e "$destination" ]] || { echo "Backup exists" >&2; exit 1; }
"${MYSQL_DUMP_BIN:-mysqldump}" --defaults-extra-file="$MYSQL_DEFAULTS_FILE" --single-transaction --quick --skip-lock-tables --databases "$DB_NAME" | gzip > "$work/database.sql.gz"
tar -C "$storage" -czf "$work/storage.tar.gz" .
( cd "$work"; sha256sum database.sql.gz storage.tar.gz > SHA256SUMS )
mv -- "$work" "$destination"
trap - EXIT
printf 'Backup saved: %s\n' "$destination"
