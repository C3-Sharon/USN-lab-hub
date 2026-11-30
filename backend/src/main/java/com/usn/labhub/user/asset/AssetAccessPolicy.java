package com.usn.labhub.user.asset;

import com.usn.labhub.user.common.utils.UserContext;
import org.springframework.stereotype.Component;

import java.util.Set;

@Component
public class AssetAccessPolicy {
    private static final Set<String> ACCESS_ROLES = Set.of(
            "SYSTEM_ADMIN", "STOCK_KEEPER", "TEACHER", "MEMBER");

    public void requireAccess() {
        if (UserContext.getRoles().stream().noneMatch(ACCESS_ROLES::contains)) {
            throw AssetApiException.operationDenied();
        }
    }

    public void requireManage() {
        if (!canManage()) {
            throw AssetApiException.operationDenied();
        }
    }

    public void requireAdmin() {
        if (!isAdmin()) {
            throw AssetApiException.retireDenied();
        }
    }

    public boolean canManage() {
        Set<String> roles = UserContext.getRoles();
        return roles.contains("SYSTEM_ADMIN") || roles.contains("STOCK_KEEPER");
    }

    public boolean isAdmin() {
        return UserContext.getRoles().contains("SYSTEM_ADMIN");
    }

    public boolean canViewAll() {
        Set<String> roles = UserContext.getRoles();
        return roles.contains("SYSTEM_ADMIN") || roles.contains("STOCK_KEEPER")
                || roles.contains("TEACHER");
    }

    public boolean canViewCost() {
        return canViewAll();
    }

    public Long requiredUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw AssetApiException.operationDenied();
        }
        return userId;
    }
}
