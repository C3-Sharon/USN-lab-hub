package com.usn.labhub.user.domain.dto.inventory;

import java.util.List;

public record StocktakeSubmitDTO(List<StocktakeSubmitLineDTO> lines) {
}
