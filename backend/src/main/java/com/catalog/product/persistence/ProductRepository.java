package com.catalog.product.persistence;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductRepository extends JpaRepository<ProductEntity, Long> {

    /** Single product with its values (a fetch join is safe here: no pagination involved). */
    @Query("select distinct p from ProductEntity p left join fetch p.values where p.id = :id")
    Optional<ProductEntity> findWithValuesById(@Param("id") long id);

    boolean existsByEan(String ean);

    boolean existsByEanAndIdNot(String ean, Long id);
}
