package com.tasker.controller;

import com.tasker.dto.response.ServiceCategoryResponse;
import com.tasker.exception.ResourceNotFoundException;
import com.tasker.repository.ServiceCategoryRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/services")
public class ServiceCategoryController {

    private final ServiceCategoryRepository categoryRepository;

    public ServiceCategoryController(ServiceCategoryRepository categoryRepository) {
        this.categoryRepository = categoryRepository;
    }

    @GetMapping
    public ResponseEntity<List<ServiceCategoryResponse>> getAllCategories() {
        return ResponseEntity.ok(categoryRepository.findByVisibleTrueOrderById().stream()
                .map(ServiceCategoryResponse::fromEntity).toList());
    }

    @GetMapping("/{id}")
    public ResponseEntity<ServiceCategoryResponse> getCategoryById(@PathVariable Integer id) {
        return ResponseEntity.ok(ServiceCategoryResponse.fromEntity(
                categoryRepository.findByIdAndVisibleTrue(id)
                        .orElseThrow(() -> new ResourceNotFoundException("ServiceCategory", "id", id))
        ));
    }
}
