package com.modhub.exception;

/**
 * 同一ハッシュのファイルが既に投稿されている場合に送出する例外。
 *
 * <p>ファイル内容のハッシュで重複を判定しているため、ファイル名が違っていても
 * 中身が同一であればこの例外になる。重複投稿を防ぐための業務エラーであり、
 * システム障害ではないので、呼び出し側ではユーザーへ「既に投稿されています」の
 * ような案内として扱うことを想定している。</p>
 *
 * <p>RuntimeException を継承した非チェック例外なので、宣言なしに送出でき、
 * トランザクション境界ではロールバックの対象になる。</p>
 */
public class DuplicateFileException extends RuntimeException {

    /**
     * @param message 重複の内容を説明するメッセージ (そのままユーザー表示やログに使われる想定)
     */
    public DuplicateFileException(String message) {
        super(message);
    }
}
