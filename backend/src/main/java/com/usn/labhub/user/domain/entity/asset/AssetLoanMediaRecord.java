package com.usn.labhub.user.domain.entity.asset;

import lombok.Data;

@Data
public class AssetLoanMediaRecord {
    private Long id;
    private Long loanId;
    private Long mediaId;
    private String mediaRole;
}
