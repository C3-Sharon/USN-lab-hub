package com.usn.labhub.user.inventory;

import com.usn.labhub.user.common.utils.UserContext;
import com.usn.labhub.user.domain.entity.inventory.StocktakeRecord;
import org.springframework.stereotype.Component;

@Component
public class StocktakeAccessPolicy {

    public void requireCreate() {
        if (!UserContext.getRoles().contains("STOCK_KEEPER")) {
            throw StocktakeApiException.operationDenied();
        }
    }

    public void requireList() {
        if (!canRead()) {
            throw StocktakeApiException.operationDenied();
        }
    }

    public void requireDetail() {
        if (!canRead()) {
            throw StocktakeApiException.notFound();
        }
    }

    public void requireSubmit(StocktakeRecord stocktake) {
        if (!userId().equals(stocktake.getCounterId())) {
            throw StocktakeApiException.operationDenied();
        }
        if (!"DRAFT".equals(stocktake.getStatus())) {
            throw StocktakeApiException.stateConflict();
        }
    }

    public void requireReview(StocktakeRecord stocktake) {
        if (userId().equals(stocktake.getCounterId())) {
            throw StocktakeApiException.selfReview();
        }
        if (!UserContext.getRoles().contains("STOCK_KEEPER")
                && !UserContext.getRoles().contains("SYSTEM_ADMIN")) {
            throw StocktakeApiException.operationDenied();
        }
    }

    public boolean canRead() {
        return UserContext.getRoles().contains("STOCK_KEEPER")
                || UserContext.getRoles().contains("SYSTEM_ADMIN");
    }

    public Long userId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw StocktakeApiException.operationDenied();
        }
        return userId;
    }
}
