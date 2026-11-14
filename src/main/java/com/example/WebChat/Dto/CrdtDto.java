package com.example.WebChat.Dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.*;

import com.fasterxml.jackson.databind.JsonNode;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@ToString
public class CrdtDto {

    @JsonProperty("type")
    String type;

    @JsonProperty("data")
    JsonNode data;

    @JsonProperty("clientId")
    String ClientId;

}
