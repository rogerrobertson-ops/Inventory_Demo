package io.github.rogerrobertson.inventory.service;

import io.github.rogerrobertson.inventory.domain.DuplicateSkuException;
import io.github.rogerrobertson.inventory.domain.MovementType;
import io.github.rogerrobertson.inventory.domain.Product;
import io.github.rogerrobertson.inventory.domain.ProductNotFoundException;
import io.github.rogerrobertson.inventory.domain.StockMovement;
import io.github.rogerrobertson.inventory.repository.ProductRepository;
import io.github.rogerrobertson.inventory.repository.StockMovementRepository;
import io.github.rogerrobertson.inventory.web.dto.CreateProductRequest;
import io.github.rogerrobertson.inventory.web.dto.PageResponse;
import io.github.rogerrobertson.inventory.web.dto.ProductResponse;
import io.github.rogerrobertson.inventory.web.dto.StockMovementRequest;
import io.github.rogerrobertson.inventory.web.dto.StockMovementResponse;
import io.github.rogerrobertson.inventory.web.dto.UpdateProductRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

@Service
@Transactional
public class InventoryService {

    static final String OPENING_STOCK_REFERENCE = "Opening stock";

    private final ProductRepository products;
    private final StockMovementRepository movements;

    public InventoryService(ProductRepository products, StockMovementRepository movements) {
        this.products = products;
        this.movements = movements;
    }

    public ProductResponse createProduct(CreateProductRequest request) {
        String sku = normaliseSku(request.sku());
        if (products.existsBySku(sku)) {
            throw new DuplicateSkuException(sku);
        }
        Product product = products.save(new Product(
                sku, request.name().trim(), request.description(), request.unitPrice(), request.reorderLevel()));

        int opening = request.initialQuantity() == null ? 0 : request.initialQuantity();
        if (opening > 0) {
            record(product, MovementType.RECEIPT, opening, OPENING_STOCK_REFERENCE);
        }
        return ProductResponse.from(product);
    }

    @Transactional(readOnly = true)
    public ProductResponse getProduct(long id) {
        return ProductResponse.from(find(id));
    }

    @Transactional(readOnly = true)
    public PageResponse<ProductResponse> listProducts(String search, int page, int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by("name").ascending().and(Sort.by("id")));
        Page<Product> result = (search == null || search.isBlank())
                ? products.findAll(pageable)
                : products.findByNameContainingIgnoreCaseOrSkuContainingIgnoreCase(search.trim(), search.trim(), pageable);
        return PageResponse.from(result.map(ProductResponse::from));
    }

    @Transactional(readOnly = true)
    public List<ProductResponse> lowStockProducts() {
        return products.findLowStock().stream().map(ProductResponse::from).toList();
    }

    public ProductResponse updateProduct(long id, UpdateProductRequest request) {
        Product product = find(id);
        product.updateDetails(request.name().trim(), request.description(), request.unitPrice(), request.reorderLevel());
        return ProductResponse.from(products.saveAndFlush(product));
    }

    public void deleteProduct(long id) {
        products.delete(find(id));
    }

    public StockMovementResponse recordMovement(long productId, StockMovementRequest request) {
        Product product = find(productId);
        StockMovement movement = record(product, request.type(), request.quantity(), request.reference());
        products.flush(); // surface optimistic-locking conflicts inside this request
        return StockMovementResponse.from(movement);
    }

    @Transactional(readOnly = true)
    public PageResponse<StockMovementResponse> movementsFor(long productId, int page, int size) {
        find(productId);
        Page<StockMovement> result = movements.findByProductIdOrderByIdDesc(productId, PageRequest.of(page, size));
        return PageResponse.from(result.map(StockMovementResponse::from));
    }

    private StockMovement record(Product product, MovementType type, int quantity, String reference) {
        int delta = type.toDelta(quantity);
        int quantityAfter = product.applyMovement(delta);
        return movements.save(new StockMovement(product, type, delta, quantityAfter, blankToNull(reference)));
    }

    private Product find(long id) {
        return products.findById(id).orElseThrow(() -> new ProductNotFoundException(id));
    }

    static String normaliseSku(String sku) {
        return sku.trim().toUpperCase(Locale.ROOT);
    }

    private static String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}
