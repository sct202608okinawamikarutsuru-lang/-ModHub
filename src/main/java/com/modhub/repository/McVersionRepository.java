package com.modhub.repository;

import com.modhub.model.McVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface McVersionRepository extends JpaRepository<McVersion, Long> {

    Optional<McVersion> findByName(String name);

    boolean existsByName(String name);
}
