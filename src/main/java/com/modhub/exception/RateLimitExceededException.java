package com.modhub.exception;

/**
 * 投稿レートリミット (1時間あたりの上限) を超えた場合に送出する例外。
 *
 * <p>短時間の大量投稿によるスパムやストレージ圧迫を防ぐための業務エラー。
 * システム障害ではないため、呼び出し側では時間を置いて再投稿するよう
 * ユーザーへ案内する扱いを想定している。</p>
 *
 * <p>RuntimeException を継承した非チェック例外なので、宣言なしに送出できる。</p>
 */
public class RateLimitExceededException extends RuntimeException {

    /**
     * @param message 上限超過の内容を説明するメッセージ (そのままユーザー表示やログに使われる想定)
     */
    public RateLimitExceededException(String message) {
        super(message);
    }
}
