package io.github.rogerrobertson.inventory.web;

import io.github.rogerrobertson.inventory.service.InventoryService;
import io.github.rogerrobertson.inventory.web.dto.CreateProductRequest;
import io.github.rogerrobertson.inventory.web.dto.PageResponse;
import io.github.rogerrobertson.inventory.web.dto.ProductResponse;
import io.github.rogerrobertson.inventory.web.dto.StockMovementRequest;
import io.github.rogerrobertson.inventory.web.dto.StockMovementResponse;
import io.github.rogerrobertson.inventory.web.dto.UpdateProductRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final InventoryService inventory;

    public ProductController(InventoryService inventory) {
        this.inventory = inventory;
    }

    @GetMapping
    public PageResponse<ProductResponse> list(
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return inventory.listProducts(search, page, size);
    }

    @GetMapping("/low-stock")
    public List<ProductResponse> lowStock() {
        return inventory.lowStockProducts();
    }

    @GetMapping("/{id}")
    public ProductResponse get(@PathVariable long id) {
        return inventory.getProduct(id);
    }

    @PostMapping
    public ResponseEntity<ProductResponse> create(@Valid @RequestBody CreateProductRequest request) {
        ProductResponse created = inventory.createProduct(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PutMapping("/{id}")
    public ProductResponse update(@PathVariable long id, @Valid @RequestBody UpdateProductRequest request) {
        return inventory.updateProduct(id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable long id) {
        inventory.deleteProduct(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/movements")
    public ResponseEntity<StockMovementResponse> recordMovement(
            @PathVariable long id, @Valid @RequestBody StockMovementRequest request) {
        StockMovementResponse movement = inventory.recordMovement(id, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().build().toUri();
        return ResponseEntity.created(location).body(movement);
    }

    @GetMapping("/{id}/movements")
    public PageResponse<StockMovementResponse> movements(
            @PathVariable long id,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        return inventory.movementsFor(id, page, size);
    }
}
