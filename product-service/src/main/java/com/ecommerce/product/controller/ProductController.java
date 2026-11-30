package com.ecommerce.product.controller;

import com.ecommerce.product.DTO.ProductRequest;
import com.ecommerce.product.model.Product;
import com.ecommerce.product.service.ProductService;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping
    public List<Product> getAllProducts() {
        return productService.getAllProducts();
    }

    /*
     * @GetMapping("/{id}")
     * public ResponseEntity<Product> getProductById(
     * 
     * @PathVariable Long id) {
     * 
     * Product product = productService.getProductById(id);
     * 
     * if (product == null) {
     * return ResponseEntity.notFound().build();
     * }
     * 
     * return ResponseEntity.ok(product);
     * }
     */

    @GetMapping("/{id}")
    public Product getProductById(@PathVariable Long id) {
        return productService.getProductById(id);
    }

    @PostMapping
    public ResponseEntity<Product> createProduct(
            @Valid @RequestBody ProductRequest request) {

        Product product = productService.createProduct(
                request.name(),
                request.price());

        return ResponseEntity.status(HttpStatus.CREATED).body(product);
    }

    /*
     * @PutMapping("/{id}")
     * public ResponseEntity<Product> updateProduct(
     * 
     * @PathVariable Long id,
     * 
     * @Valid @RequestBody ProductRequest request) {
     * 
     * Product product = productService.updateProduct(
     * id,
     * request.name(),
     * request.price());
     * 
     * if (product == null) {
     * return ResponseEntity.notFound().build();
     * }
     * 
     * return ResponseEntity.ok(product);
     * }
     */

    @PutMapping("/{id}")
    public Product updateProduct(
            @PathVariable Long id,
            @Valid @RequestBody ProductRequest request) {

        return productService.updateProduct(
                id,
                request.name(),
                request.price());
    }

    /*
     * @DeleteMapping("/{id}")
     * public ResponseEntity<Void> deleteProduct(
     * 
     * @PathVariable Long id) {
     * 
     * boolean deleted = productService.deleteProduct(id);
     * 
     * if (!deleted) {
     * return ResponseEntity.notFound().build();
     * }
     * 
     * return ResponseEntity.noContent().build();
     * }
     */

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteProduct(@PathVariable Long id) {

        productService.deleteProduct(id);

        return ResponseEntity.noContent().build();
    }
}