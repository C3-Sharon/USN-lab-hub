package com.usn.labhub.user.domain.vo.asset;

import java.util.List;

public record AssetMaintenancePageVO(long total, int page, int pageSize,
                                     List<AssetMaintenanceVO> items) {
}
