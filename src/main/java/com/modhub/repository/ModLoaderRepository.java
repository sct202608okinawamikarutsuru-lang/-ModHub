package com.modhub.repository;

import com.modhub.model.ModLoader;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ModLoaderRepository extends JpaRepository<ModLoader, Long> {

    Optional<ModLoader> findByName(String name);

    boolean existsByName(String name);
}
