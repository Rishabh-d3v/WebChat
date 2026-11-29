package com.example.WebChat.Dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor
public class RagResponse {
    @JsonProperty("answer")
    private String answer;
    @JsonProperty("source")
    private RagRequest.Source source;
    @JsonProperty("mode")
    private RagRequest.Mode mode;
    /** Number of retrieved chunks sent to the model. */
    @JsonProperty("chunksUsed")
    private int chunksUsed;
    /** Number of chunks the source was split into. */
    @JsonProperty("totalChunks")
    private int totalChunks;
    /** True when the source was larger than the context budget and only part of it was sent. */
    @JsonProperty("truncated")
    private boolean truncated;
    @JsonProperty("model")
    private String model;
}
