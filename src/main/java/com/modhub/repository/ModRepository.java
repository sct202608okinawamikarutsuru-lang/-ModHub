package com.modhub.repository;

import com.modhub.model.Mod;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;

public interface ModRepository extends JpaRepository<Mod, Long>, JpaSpecificationExecutor<Mod> {

    Optional<Mod> findByFileHash(String fileHash);

    List<Mod> findAllByOrderByCreatedAtDesc();
}
