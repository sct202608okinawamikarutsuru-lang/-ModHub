#!/usr/bin/env bash
# 参考: 同一ホストのUnixソケットに接続するclamdscan向け。
# clamd.conf で AlertExceedsMax yes、ScanArchive yes、ファイル/展開サイズの十分な上限を設定し、
# 定義ファイルを更新していること。正常・検出・検査不能を実環境で試すこと。
set -euo pipefail
[[ "$#" -eq 1 && -f "$1" && "$1" = /* ]] || exit 2
exec clamdscan --fdpass --no-summary "$1"
