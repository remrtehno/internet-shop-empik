package com.catalog.repository;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.catalog.model.ProductEntity;

public interface ProductRepository extends JpaRepository<ProductEntity, Long> {

    /** Single product with its values (a fetch join is safe here: no pagination involved). */
    @Query("select distinct p from ProductEntity p left join fetch p.values where p.id = :id")
    Optional<ProductEntity> findWithValuesById(@Param("id") long id);

    /**
     * Locks the product row ({@code FOR UPDATE}) before any value row is touched: the same order as the bulk path, so
     * a manual save waits for a running batch and then sees the version it committed.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from ProductEntity p where p.id = :id")
    Optional<ProductEntity> findByIdForUpdate(@Param("id") long id);

    boolean existsByEan(String ean);

    boolean existsByEanAndIdNot(String ean, Long id);
}
