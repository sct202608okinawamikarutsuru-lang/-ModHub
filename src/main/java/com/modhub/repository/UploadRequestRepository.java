package com.modhub.repository;

import com.modhub.model.UploadRequest;
import com.modhub.model.UploadStatus;
import com.modhub.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * アップロード申請（{@link UploadRequest}）の永続化を担うリポジトリ。
 *
 * <p>申請者本人の履歴表示、管理者の審査待ち一覧、未審査件数のバッジ表示など、
 * 「誰の申請か」と「どの状態か」を軸にした取得が中心になる。
 * 削除申請の {@link DeletionRequestRepository} と同じ流儀に揃えている。</p>
 */
public interface UploadRequestRepository extends JpaRepository<UploadRequest, Long> {

    /** 申請者本人の申請履歴を、申請日時の新しい順に取得する（申請履歴画面用）。 */
    List<UploadRequest> findByUserOrderByRequestedAtDesc(User user);

    /** 指定した状態の申請を、申請日時の古い順に取得する（管理者の審査待ち一覧用）。 */
    List<UploadRequest> findByStatusOrderByRequestedAtAsc(UploadStatus status);

    /** 全申請を申請日時の新しい順に取得する（管理者の履歴表示用）。 */
    List<UploadRequest> findAllByOrderByRequestedAtDesc();

    /** 指定した状態の申請件数を取得する（未審査件数のバッジ表示用）。 */
    long countByStatus(UploadStatus status);

    /** 同一ファイルが指定した状態で既に申請されているか（審査中の重複申請の抑止用）。 */
    boolean existsByFileHashAndStatus(String fileHash, UploadStatus status);
}
