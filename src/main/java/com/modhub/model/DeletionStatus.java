package com.modhub.model;

/**
 * 削除申請（{@link DeletionRequest}）の審査状態。
 *
 * <p>申請時は {@link #PENDING} で作成され、管理者の判断により
 * {@link #APPROVED} または {@link #REJECTED} へ遷移する。</p>
 */
public enum DeletionStatus {
    /** 申請中 */
    PENDING,
    /** 承認済み */
    APPROVED,
    /** 却下 */
    REJECTED
}
