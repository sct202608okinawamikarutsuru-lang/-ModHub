package com.modhub.repository;

import com.modhub.model.DeletionRequest;
import com.modhub.model.DeletionStatus;
import com.modhub.model.Mod;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * 削除申請（{@link DeletionRequest}）の永続化を担うリポジトリ。
 *
 * <p>管理者の審査待ち一覧や、同一 Mod に対する重複申請のチェックなど、
 * 状態と対象 Mod を軸にした取得が中心になる。</p>
 */
public interface DeletionRequestRepository extends JpaRepository<DeletionRequest, Long> {

    /** 指定した状態の申請を、申請日時の古い順に取得する（審査待ち一覧用）。 */
    List<DeletionRequest> findByStatusOrderByRequestedAtAsc(DeletionStatus status);

    /** 対象 Mod と状態が一致する申請を1件取得する。 */
    Optional<DeletionRequest> findByModAndStatus(Mod mod, DeletionStatus status);

    /** 対象 Mod に対して指定した状態の申請が既にあるか（重複申請の抑止用）。 */
    boolean existsByModAndStatus(Mod mod, DeletionStatus status);

    /** 対象 Mod に対する申請履歴を、申請日時の新しい順に取得する。 */
    List<DeletionRequest> findByModOrderByRequestedAtDesc(Mod mod);
}
