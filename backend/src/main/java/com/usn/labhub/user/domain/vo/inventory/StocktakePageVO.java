package com.usn.labhub.user.domain.vo.inventory;

import java.util.List;

public record StocktakePageVO(long total, int page, int pageSize, List<StocktakeHeaderVO> items) {
}
