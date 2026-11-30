package com.usn.labhub.user.domain.vo.asset;

import java.util.List;

public record AssetLoanPageVO(long total, int page, int pageSize, List<AssetLoanVO> items) {
}
