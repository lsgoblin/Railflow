package com.railflow.agent;

import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;

/** Internal contract checkpoint only. Never include message text, IDs, argument values or provider errors. */
public final class AgentRejection extends ApiException {
    final String checkpoint;

    public AgentRejection(String checkpoint) {
        super(ErrorCode.AI_INVALID_RESPONSE);
        this.checkpoint = checkpoint;
    }
}
