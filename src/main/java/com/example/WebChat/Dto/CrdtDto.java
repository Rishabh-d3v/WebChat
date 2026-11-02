package com.example.WebChat.Dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.*;

import java.util.List;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@ToString
public class CrdtDto {

    @JsonProperty("type")
    String type;

    @JsonProperty("data")
    List<Integer> data;

    @JsonProperty("clientId")
    String ClientId;

}
