package com.example.WebChat.Dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@ToString
public class RagRequest {

    /** Which knowledge source to read from. */
    public enum Source { PRIVATE, GROUP, OT, CRDT }

    /** What the assistant should do with the retrieved context. */
    public enum Mode { ASK, SUMMARIZE, REPLY }

    @JsonProperty("source")
    private Source source;

    /** PRIVATE: chatId, GROUP / OT: roomId, CRDT: document id (informational). */
    @JsonProperty("targetId")
    private String targetId;

    @JsonProperty("mode")
    private Mode mode = Mode.ASK;

    /** The user's question / instruction. Optional for SUMMARIZE and REPLY. */
    @JsonProperty("query")
    private String query;

    /**
     * Raw text supplied by the client. Required for CRDT (the server only relays CRDT
     * updates and never holds the document). Ignored for the other sources.
     */
    @JsonProperty("context")
    private String context;
}
