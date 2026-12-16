package io.github.rogerrobertson.inventory.web;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Exercises the API end to end over HTTP semantics, against the real Flyway schema in H2.
 * Each test runs in a transaction that is rolled back afterwards.
 */
@SpringBootTest(properties = "inventory.demo-data.enabled=false")
@Transactional
class ProductApiIntegrationTest {

    private static final Pattern ID = Pattern.compile("\"id\"\\s*:\\s*(\\d+)");

    @Autowired
    private WebApplicationContext context;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void createsAProductWithOpeningStock() throws Exception {
        create("""
                {"sku":"crate-01","name":"Plastic crate","unitPrice":12.50,"initialQuantity":10,"reorderLevel":4}
                """)
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/products/" + idOf(lastResult))))
                .andExpect(jsonPath("$.sku").value("CRATE-01"))
                .andExpect(jsonPath("$.quantityOnHand").value(10))
                .andExpect(jsonPath("$.lowStock").value(false));

        mvc.perform(get("/api/products/{id}/movements", idOf(lastResult)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].type").value("RECEIPT"))
                .andExpect(jsonPath("$.content[0].quantity").value(10));
    }

    @Test
    void stockMovementsUpdateStockAndTheLowStockList() throws Exception {
        long id = idOf(create("""
                {"sku":"TAPE-1","name":"Tape","unitPrice":1.95,"initialQuantity":8,"reorderLevel":5}
                """).andReturn());

        movement(id, """
                {"type":"SHIPMENT","quantity":4,"reference":"SO-1001"}
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quantity").value(-4))
                .andExpect(jsonPath("$.quantityAfter").value(4))
                .andExpect(jsonPath("$.reference").value("SO-1001"));

        mvc.perform(get("/api/products/{id}", id))
                .andExpect(jsonPath("$.quantityOnHand").value(4))
                .andExpect(jsonPath("$.lowStock").value(true));
        mvc.perform(get("/api/products/low-stock"))
                .andExpect(jsonPath("$[*].sku", hasItem("TAPE-1")));

        movement(id, """
                {"type":"RECEIPT","quantity":20,"reference":"PO-77"}
                """).andExpect(status().isCreated());

        mvc.perform(get("/api/products/low-stock"))
                .andExpect(jsonPath("$[*].sku", not(hasItem("TAPE-1"))));
    }

    @Test
    void shippingMoreThanOnHandIsAConflict() throws Exception {
        long id = idOf(create("""
                {"sku":"BOX-9","name":"Box","unitPrice":0.85,"initialQuantity":2,"reorderLevel":0}
                """).andReturn());

        movement(id, """
                {"type":"SHIPMENT","quantity":3}
                """)
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Insufficient stock"))
                .andExpect(jsonPath("$.available").value(2))
                .andExpect(jsonPath("$.requested").value(3));
    }

    @Test
    void zeroQuantityMovementIsABadRequest() throws Exception {
        long id = idOf(create("""
                {"sku":"BOX-10","name":"Box","unitPrice":0.85,"reorderLevel":0}
                """).andReturn());

        movement(id, """
                {"type":"RECEIPT","quantity":0}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid stock movement"));
    }

    @Test
    void duplicateSkuIsAConflict() throws Exception {
        String body = """
                {"sku":"DUP-1","name":"First","unitPrice":1,"reorderLevel":0}
                """;
        create(body).andExpect(status().isCreated());
        create(body.replace("DUP-1", "dup-1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Duplicate SKU"));
    }

    @Test
    void invalidRequestListsTheFieldErrors() throws Exception {
        create("""
                {"sku":"has spaces","name":"","unitPrice":-1}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors.sku").exists())
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.unitPrice").exists())
                .andExpect(jsonPath("$.errors.reorderLevel").exists());
    }

    @Test
    void updatesDetailsButNotSkuOrStock() throws Exception {
        long id = idOf(create("""
                {"sku":"UPD-1","name":"Old name","unitPrice":5,"initialQuantity":3,"reorderLevel":1}
                """).andReturn());

        mvc.perform(put("/api/products/{id}", id).contentType(MediaType.APPLICATION_JSON).content("""
                        {"name":"New name","description":"Now with a description","unitPrice":6.25,"reorderLevel":2}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("New name"))
                .andExpect(jsonPath("$.unitPrice").value(6.25))
                .andExpect(jsonPath("$.sku").value("UPD-1"))
                .andExpect(jsonPath("$.quantityOnHand").value(3));
    }

    @Test
    void searchMatchesNameOrSku() throws Exception {
        create("""
                {"sku":"SRCH-PALLET","name":"Euro pallet","unitPrice":14.9,"reorderLevel":0}
                """);
        create("""
                {"sku":"SRCH-LABEL","name":"Thermal labels","unitPrice":11.5,"reorderLevel":0}
                """);

        mvc.perform(get("/api/products").param("search", "pallet"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].sku").value("SRCH-PALLET"));
        mvc.perform(get("/api/products").param("search", "srch-"))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void deleteRemovesTheProduct() throws Exception {
        long id = idOf(create("""
                {"sku":"DEL-1","name":"Gone soon","unitPrice":1,"initialQuantity":1,"reorderLevel":0}
                """).andReturn());

        mvc.perform(delete("/api/products/{id}", id)).andExpect(status().isNoContent());
        mvc.perform(get("/api/products/{id}", id))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Product not found"));
    }

    @Test
    void pageSizeIsCapped() throws Exception {
        mvc.perform(get("/api/products").param("size", "1000")).andExpect(status().isBadRequest());
    }

    @Test
    void healthEndpointIsUp() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    // ---- helpers ------------------------------------------------------------------------------

    private MvcResult lastResult;

    private ResultActions create(String json) throws Exception {
        ResultActions actions = mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(json));
        lastResult = actions.andReturn();
        return actions;
    }

    private ResultActions movement(long productId, String json) throws Exception {
        return mvc.perform(post("/api/products/{id}/movements", productId)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static long idOf(MvcResult result) throws Exception {
        Matcher matcher = ID.matcher(result.getResponse().getContentAsString());
        if (!matcher.find()) {
            throw new AssertionError("No id in response: " + result.getResponse().getContentAsString());
        }
        return Long.parseLong(matcher.group(1));
    }
}
