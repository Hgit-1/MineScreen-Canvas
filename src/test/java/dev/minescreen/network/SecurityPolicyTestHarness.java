package dev.minescreen.network;

/** Dependency-free truth-table regression tests for common client/server trust decisions. */
public final class SecurityPolicyTestHarness {
    private SecurityPolicyTestHarness() {
    }

    public static void main(String[] args) {
        require(SourceReferencePolicy.permitsHttp(true, false, false, false),
                "Explicit allow_http must work on a dedicated server");
        require(SourceReferencePolicy.permitsHttp(false, true, true, false),
                "Default unrestricted private single-player must permit HTTP");
        require(!SourceReferencePolicy.permitsHttp(false, true, true, true),
                "Opening an integrated world to LAN must restore the HTTP restriction");
        require(!SourceReferencePolicy.permitsHttp(false, true, false, false),
                "Dedicated multiplayer must not inherit the single-player bypass");
        require(!SourceReferencePolicy.permitsHttp(false, false, true, false),
                "Disabling unrestricted_singleplayer must restore the HTTP restriction");
        var owner = java.util.UUID.randomUUID();
        var guest = java.util.UUID.randomUUID();
        require(TrainProfilePolicy.mayEdit(owner, owner, false), "Owner must be able to edit");
        require(!TrainProfilePolicy.mayEdit(guest, owner, false), "Cannot edit another player's train");
        require(!TrainProfilePolicy.mayEdit(guest, null, false), "No implicit access to unowned trains");
        require(TrainProfilePolicy.mayEdit(guest, owner, true), "Operator must be able to edit");
        var stops = TrainProfilePolicy.stops(java.util.Collections.nCopies(129, "站".repeat(129)));
        require(stops.size() == 128 && stops.getLast().length() == 128,
                "Sender must respect receiver stop count and length limits");
        require(TrainProfilePolicy.name("x".repeat(127) + "🚆").length() == 127,
                "Name truncation must preserve surrogate pairs");
        try {
            TrainProfilePolicy.count(129, TrainProfilePolicy.MAX_STOPS);
            throw new AssertionError("Invalid count must fail before reading the next field");
        } catch (IllegalArgumentException expected) {
            // Invalid counts must not silently shift the read position.
        }
        System.out.println("securityPolicyTest=passed");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
