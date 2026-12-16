package io.github.rogerrobertson.inventory.service;

import io.github.rogerrobertson.inventory.domain.DuplicateSkuException;
import io.github.rogerrobertson.inventory.domain.InsufficientStockException;
import io.github.rogerrobertson.inventory.domain.MovementType;
import io.github.rogerrobertson.inventory.domain.Product;
import io.github.rogerrobertson.inventory.domain.ProductNotFoundException;
import io.github.rogerrobertson.inventory.domain.StockMovement;
import io.github.rogerrobertson.inventory.repository.ProductRepository;
import io.github.rogerrobertson.inventory.repository.StockMovementRepository;
import io.github.rogerrobertson.inventory.web.dto.CreateProductRequest;
import io.github.rogerrobertson.inventory.web.dto.ProductResponse;
import io.github.rogerrobertson.inventory.web.dto.StockMovementRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventoryServiceTest {

    @Mock
    private ProductRepository products;

    @Mock
    private StockMovementRepository movements;

    @InjectMocks
    private InventoryService service;

    @Test
    void normalisesSkuAndRecordsOpeningStockAsAReceipt() {
        when(products.existsBySku("ABC-1")).thenReturn(false);
        when(products.save(any(Product.class))).thenAnswer(call -> call.getArgument(0));
        when(movements.save(any(StockMovement.class))).thenAnswer(call -> call.getArgument(0));

        ProductResponse created = service.createProduct(
                new CreateProductRequest(" abc-1 ", " Widget ", null, new BigDecimal("4.50"), 12, 3));

        assertThat(created.sku()).isEqualTo("ABC-1");
        assertThat(created.name()).isEqualTo("Widget");
        assertThat(created.quantityOnHand()).isEqualTo(12);

        ArgumentCaptor<StockMovement> saved = ArgumentCaptor.forClass(StockMovement.class);
        verify(movements).save(saved.capture());
        assertThat(saved.getValue().getType()).isEqualTo(MovementType.RECEIPT);
        assertThat(saved.getValue().getQuantity()).isEqualTo(12);
        assertThat(saved.getValue().getReference()).isEqualTo(InventoryService.OPENING_STOCK_REFERENCE);
    }

    @Test
    void noOpeningMovementWhenThereIsNoInitialStock() {
        when(products.existsBySku("ABC-2")).thenReturn(false);
        when(products.save(any(Product.class))).thenAnswer(call -> call.getArgument(0));

        service.createProduct(new CreateProductRequest("ABC-2", "Widget", null, BigDecimal.ONE, null, 0));

        verify(movements, never()).save(any());
    }

    @Test
    void rejectsDuplicateSku() {
        when(products.existsBySku("ABC-1")).thenReturn(true);

        assertThatThrownBy(() -> service.createProduct(
                new CreateProductRequest("abc-1", "Widget", null, BigDecimal.ONE, 0, 0)))
                .isInstanceOf(DuplicateSkuException.class);
        verify(products, never()).save(any());
    }

    @Test
    void shipmentLargerThanStockIsRejectedAndNothingIsRecorded() {
        Product product = new Product("ABC-1", "Widget", null, BigDecimal.ONE, 0);
        product.applyMovement(2);
        when(products.findById(1L)).thenReturn(Optional.of(product));

        assertThatThrownBy(() -> service.recordMovement(1L, new StockMovementRequest(MovementType.SHIPMENT, 5, "SO-1")))
                .isInstanceOf(InsufficientStockException.class);
        verify(movements, never()).save(any());
        assertThat(product.getQuantityOnHand()).isEqualTo(2);
    }

    @Test
    void unknownProductIsReported() {
        when(products.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getProduct(99L))
                .isInstanceOf(ProductNotFoundException.class)
                .hasMessageContaining("99");
    }
}
