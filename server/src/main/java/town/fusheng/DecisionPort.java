package town.fusheng;

import java.util.List;

interface DecisionPort {
    record Observation(String actor, String personality, int trust, String time, String place,
                       List<World.Memory> memories, String situation, String playerText, List<String> actions) {}
    record Decision(String actionId, String line, List<String> evidence) {
        int index() { return Integer.parseInt(actionId.substring(1)) - 1; }
    }

    Decision decide(Observation observation) throws Exception;
}
