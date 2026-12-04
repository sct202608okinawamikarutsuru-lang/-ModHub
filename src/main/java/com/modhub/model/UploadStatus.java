package com.modhub.model;

/**
 * アップロード申請（{@link UploadRequest}）の審査状態。
 *
 * <p>申請時は {@link #PENDING} で作成され、管理者の判断により
 * {@link #APPROVED} または {@link #REJECTED} へ遷移する。
 * 削除申請の {@link DeletionStatus} と同じ3状態のパターンに揃えている。</p>
 */
public enum UploadStatus {
    /** 審査中 */
    PENDING,
    /** 承認済み（公開済み） */
    APPROVED,
    /** 却下 */
    REJECTED
}
