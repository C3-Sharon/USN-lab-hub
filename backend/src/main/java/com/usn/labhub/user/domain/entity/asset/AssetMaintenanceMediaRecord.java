package com.usn.labhub.user.domain.entity.asset;

import lombok.Data;

@Data
public class AssetMaintenanceMediaRecord {
    private Long id;
    private Long maintenanceId;
    private Long mediaId;
}
