package com.modhub.exception;

/**
 * DB確定後の本番ディレクトリへのファイル移動に失敗した場合に送出する例外。
 *
 * <p>アップロードは「一時ディレクトリへ保存 → DB へ登録 → 本番ディレクトリへ移動」の
 * 順で進むため、この段階の失敗は DB とファイルの不整合につながりかねない重大なエラー。
 * 非チェック例外として送出することでトランザクションをロールバックさせ、
 * 「DB にだけレコードが残る」状態を防ぐ狙いがある。夜間バッチの孤児掃除は、
 * それでも残ってしまった不整合を後から解消するための保険である。</p>
 */
public class FileMoveFailedException extends RuntimeException {

    /**
     * @param message どのファイルの移動に失敗したかなどを説明するメッセージ
     * @param cause   元になった例外 (IOException など)。原因の連鎖を失わないよう必ず保持する
     */
    public FileMoveFailedException(String message, Throwable cause) {
        super(message, cause);
    }
}
