package com.modhub.repository;

import com.modhub.model.Mod;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.time.LocalDateTime;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

/**
 * Mod（{@link Mod}）の永続化を担うリポジトリ。
 *
 * <p>基本的な CRUD に加え、条件を動的に組み立てる検索のために
 * {@link JpaSpecificationExecutor} も継承している。</p>
 */
public interface ModRepository extends JpaRepository<Mod, Long>, JpaSpecificationExecutor<Mod> {

    /** ファイルハッシュが一致する Mod を取得する（同一ファイルの重複投稿チェック用）。 */
    Optional<Mod> findByFileHash(String fileHash);

    Optional<Mod> findByIdAndWithdrawnAtIsNull(Long id);
    boolean existsByThumbnailNameAndWithdrawnAtIsNull(String thumbnailName);
    Page<Mod> findByWithdrawnAtIsNotNullOrderByWithdrawnAtDesc(Pageable pageable);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Mod m set m.withdrawnAt = :at, m.withdrawnReason = :reason where m.id = :id and m.withdrawnAt is null")
    int withdraw(@Param("id") Long id, @Param("at") LocalDateTime at, @Param("reason") String reason);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Mod m set m.withdrawnAt = null where m.id = :id and m.withdrawnAt is not null")
    int restore(@Param("id") Long id);

    /** 全 Mod を投稿日時の新しい順に取得する（一覧表示用）。 */
    List<Mod> findAllByOrderByCreatedAtDesc();
}
