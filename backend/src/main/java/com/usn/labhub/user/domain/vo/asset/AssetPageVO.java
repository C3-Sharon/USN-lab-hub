package com.usn.labhub.user.domain.vo.asset;

import java.util.List;

public record AssetPageVO(long total, int page, int pageSize, List<AssetVO> items) {
}
