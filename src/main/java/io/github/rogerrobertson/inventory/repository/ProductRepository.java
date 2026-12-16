package io.github.rogerrobertson.inventory.repository;

import io.github.rogerrobertson.inventory.domain.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface ProductRepository extends JpaRepository<Product, Long> {

    boolean existsBySku(String sku);

    Page<Product> findByNameContainingIgnoreCaseOrSkuContainingIgnoreCase(String name, String sku, Pageable pageable);

    @Query("select p from Product p where p.quantityOnHand <= p.reorderLevel order by p.quantityOnHand asc, p.sku asc")
    List<Product> findLowStock();
}
