package com.moyz.adi.ecommerce.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EcLogisticsTrackItem {
    private String time;
    private String location;
    private String status;
    private String description;
}
