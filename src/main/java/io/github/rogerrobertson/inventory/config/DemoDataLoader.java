package io.github.rogerrobertson.inventory.config;

import io.github.rogerrobertson.inventory.repository.ProductRepository;
import io.github.rogerrobertson.inventory.service.InventoryService;
import io.github.rogerrobertson.inventory.web.dto.CreateProductRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/**
 * Seeds a handful of products into an empty database so the API has something to show.
 * Turn it off with {@code INVENTORY_DEMO_DATA_ENABLED=false}.
 */
@Component
@ConditionalOnProperty(name = "inventory.demo-data.enabled", havingValue = "true")
class DemoDataLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataLoader.class);

    private final ProductRepository products;
    private final InventoryService inventory;

    DemoDataLoader(ProductRepository products, InventoryService inventory) {
        this.products = products;
        this.inventory = inventory;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (products.count() > 0) {
            return;
        }
        List<CreateProductRequest> demo = List.of(
                product("PAL-EUR-001", "EUR pallet 1200x800", "Standard wooden Euro pallet", "14.90", 240, 50),
                product("BOX-S-100", "Shipping box, small", "Single-wall carton, 300x200x150 mm", "0.85", 1200, 300),
                product("BOX-L-100", "Shipping box, large", "Double-wall carton, 600x400x400 mm", "2.40", 180, 200),
                product("TAPE-48-66", "Packing tape 48 mm x 66 m", "Low-noise polypropylene tape", "1.95", 75, 100),
                product("LBL-THERM-4X6", "Thermal labels 4x6\"", "Roll of 500 direct thermal labels", "11.50", 40, 10),
                product("SCN-HH-2D", "Handheld 2D barcode scanner", "Corded USB scanner for goods-in", "129.00", 6, 2));
        demo.forEach(inventory::createProduct);
        log.info("Loaded {} demo products", demo.size());
    }

    private static CreateProductRequest product(
            String sku, String name, String description, String price, int stock, int reorderLevel) {
        return new CreateProductRequest(sku, name, description, new BigDecimal(price), stock, reorderLevel);
    }
}
