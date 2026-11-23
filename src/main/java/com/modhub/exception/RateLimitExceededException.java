package com.modhub.exception;

/** 投稿レートリミット (1時間あたりの上限) を超えた場合に送出する。 */
public class RateLimitExceededException extends RuntimeException {
    public RateLimitExceededException(String message) {
        super(message);
    }
}
