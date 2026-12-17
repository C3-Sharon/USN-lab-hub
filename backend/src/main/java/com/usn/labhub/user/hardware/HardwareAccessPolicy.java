package com.usn.labhub.user.hardware;

import com.usn.labhub.user.common.utils.UserContext;
import com.usn.labhub.user.domain.entity.hardware.HardwareProjectContext;
import org.springframework.stereotype.Component;

import java.util.Set;

@Component
public class HardwareAccessPolicy {

    public boolean canRead(HardwareProjectContext context) {
        Set<String> roles = UserContext.getRoles();
        return roles.contains("SYSTEM_ADMIN")
                || roles.contains("TEACHER")
                || context.getProjectRole() != null;
    }

    public boolean canManage(HardwareProjectContext context) {
        return isSystemAdmin() || "OWNER".equals(context.getProjectRole())
                || "MAINTAINER".equals(context.getProjectRole());
    }

    public boolean canPrivileged(HardwareProjectContext context) {
        return isSystemAdmin() || "OWNER".equals(context.getProjectRole());
    }

    private boolean isSystemAdmin() {
        return UserContext.getRoles().contains("SYSTEM_ADMIN");
    }
}
