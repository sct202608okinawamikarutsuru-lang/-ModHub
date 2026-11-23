package com.modhub.repository;

import com.modhub.model.DeletionRequest;
import com.modhub.model.DeletionStatus;
import com.modhub.model.Mod;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DeletionRequestRepository extends JpaRepository<DeletionRequest, Long> {

    List<DeletionRequest> findByStatusOrderByRequestedAtAsc(DeletionStatus status);

    Optional<DeletionRequest> findByModAndStatus(Mod mod, DeletionStatus status);

    boolean existsByModAndStatus(Mod mod, DeletionStatus status);

    List<DeletionRequest> findByModOrderByRequestedAtDesc(Mod mod);
}
