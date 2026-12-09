package com.boloenglish.tutor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * The state of a debate or a group discussion, kept as JSON in {@link PracticeSession#getRoomJson()}.
 * Everything that reads or changes it goes through here, so the JSON field names live in one place.
 */
public final class RoomState {
    public static final String DEBATE = "debate";
    public static final String GD = "gd";
    public static final String DISCUSSION = "discussion";
    public static final String SUMMARY = "summary";
    public static final String DONE = "done";

    private final ObjectNode node;

    public RoomState(ObjectNode node) {
        this.node = node;
    }

    /** @param side the learner's side, "for" or "against" */
    public static RoomState debate(String motionId, String side, String opponentId) {
        ObjectNode n = JsonNodeFactory.instance.objectNode();
        n.put("type", DEBATE);
        n.put("motion", motionId);
        n.put("side", side);
        n.put("opponent", opponentId);
        n.put("round", 0);
        n.put("finished", false);
        n.putArray("lastBeat");
        return new RoomState(n);
    }

    public static RoomState gd(String topicId, String moderatorId, List<RoomRules.Participant> participants, Instant endsAt) {
        ObjectNode n = JsonNodeFactory.instance.objectNode();
        n.put("type", GD);
        n.put("topic", topicId);
        n.put("moderator", moderatorId);
        ArrayNode list = n.putArray("participants");
        for (RoomRules.Participant p : participants) list.addObject().put("id", p.id()).put("role", p.role());
        n.put("phase", DISCUSSION);
        n.put("endsAt", endsAt.toString());
        n.put("beats", 0);
        n.put("silentBeats", 0);
        n.put("invited", false);
        n.putObject("entries").put("self", 0).put("invited", 0);
        n.put("summaryGiven", false);
        n.putArray("lastBeat");
        return new RoomState(n);
    }

    public ObjectNode node() {
        return node;
    }

    public boolean isDebate() {
        return DEBATE.equals(node.path("type").asText());
    }

    public boolean isGd() {
        return GD.equals(node.path("type").asText());
    }

    /** The message numbers of the AI lines in the latest beat. */
    public List<Integer> lastBeat() {
        List<Integer> seqs = new ArrayList<>();
        for (JsonNode n : node.path("lastBeat")) seqs.add(n.asInt());
        return seqs;
    }

    public void setLastBeat(List<Integer> seqs) {
        ArrayNode list = node.putArray("lastBeat");
        seqs.forEach(list::add);
    }

    // ---- debate ----

    public String motion() {
        return node.path("motion").asText();
    }

    /** The learner's side: "for" or "against". */
    public String side() {
        return node.path("side").asText("for");
    }

    public String opponent() {
        return node.path("opponent").asText();
    }

    /** The index of the learner's next speech, 0-3; 4 once the closing speech was made. */
    public int round() {
        return node.path("round").asInt();
    }

    public void setRound(int round) {
        node.put("round", round);
    }

    public void setFinished(boolean finished) {
        node.put("finished", finished);
    }

    /** Whether the debate or the discussion has run its course. */
    public boolean finished() {
        return isGd() ? DONE.equals(phase()) : node.path("finished").asBoolean();
    }

    // ---- group discussion ----

    public String topic() {
        return node.path("topic").asText();
    }

    public String moderator() {
        return node.path("moderator").asText();
    }

    public List<RoomRules.Participant> participants() {
        List<RoomRules.Participant> list = new ArrayList<>();
        for (JsonNode p : node.path("participants")) list.add(new RoomRules.Participant(p.path("id").asText(), p.path("role").asText()));
        return list;
    }

    /** discussion | summary | done */
    public String phase() {
        return node.path("phase").asText(DISCUSSION);
    }

    public void setPhase(String phase) {
        node.put("phase", phase);
    }

    public Instant endsAt() {
        try {
            return Instant.parse(node.path("endsAt").asText());
        } catch (RuntimeException e) {
            return Instant.EPOCH;
        }
    }

    public void setEndsAt(Instant endsAt) {
        node.put("endsAt", endsAt.toString());
    }

    public int beats() {
        return node.path("beats").asInt();
    }

    public void setBeats(int beats) {
        node.put("beats", beats);
    }

    /** How many beats in a row went by without the learner. */
    public int silentBeats() {
        return node.path("silentBeats").asInt();
    }

    public void setSilentBeats(int silentBeats) {
        node.put("silentBeats", silentBeats);
    }

    /** Whether the latest beat ended with an invitation to the learner. */
    public boolean invited() {
        return node.path("invited").asBoolean();
    }

    public void setInvited(boolean invited) {
        node.put("invited", invited);
    }

    public int selfEntries() {
        return node.path("entries").path("self").asInt();
    }

    public int invitedEntries() {
        return node.path("entries").path("invited").asInt();
    }

    /** Counts one time the learner joined the discussion, on their own or after being asked. */
    public void countEntry(boolean invited) {
        ObjectNode entries = node.get("entries") instanceof ObjectNode o ? o : node.putObject("entries");
        String key = invited ? "invited" : "self";
        entries.put(key, entries.path(key).asInt() + 1);
    }

    public boolean summaryGiven() {
        return node.path("summaryGiven").asBoolean();
    }

    public void setSummaryGiven(boolean given) {
        node.put("summaryGiven", given);
    }
}
