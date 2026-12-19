package com.usn.labhub.user.domain.dto.inventory;

import java.util.List;

public record StocktakeCreateDTO(List<StocktakeLineCreateDTO> lines) {
}
