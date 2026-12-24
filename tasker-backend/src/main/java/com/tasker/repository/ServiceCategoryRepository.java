package com.tasker.repository;

import com.tasker.model.ServiceCategory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** Services in the database. Only the "visible" searches may be used for clients. */
@Repository
public interface ServiceCategoryRepository extends JpaRepository<ServiceCategory, Integer> {
    List<ServiceCategory> findByVisibleTrueOrderById();
    Optional<ServiceCategory> findByIdAndVisibleTrue(Integer id);
}
