package io.coffeeshop.inventory.repository;

import io.coffeeshop.inventory.entity.InventoryOrderDecisionEntity;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InventoryOrderDecisionRepository
        extends JpaRepository<InventoryOrderDecisionEntity, UUID> {
}
