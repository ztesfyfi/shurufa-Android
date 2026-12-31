package com.ztesfyfi.ime;

/** Pure decision table for space and enter behavior while composing text. */
final class InputCommitPolicy {
    enum Action {
        INSERT_SPACE,
        COMMIT_FIRST_CANDIDATE,
        COMMIT_RAW_COMPOSING,
        SEND_EDITOR_ENTER
    }

    private InputCommitPolicy() {}

    static Action forSpace(boolean english, boolean hasComposing, boolean hasCandidates) {
        if (!english && hasComposing && hasCandidates) {
            return Action.COMMIT_FIRST_CANDIDATE;
        }
        return Action.INSERT_SPACE;
    }

    static Action forEnter(boolean hasComposing) {
        return hasComposing ? Action.COMMIT_RAW_COMPOSING : Action.SEND_EDITOR_ENTER;
    }
}
