package com.aaayq.autolang;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * Identifies common unsigned player-chat formats inside system/game messages.
 * A sender is accepted only when its name is present in the current player list.
 */
final class ChatMessageClassifier {
    private static final String[] DELIMITERS = {":", "：", " »", " ›", " |", " >"};

    private ChatMessageClassifier() {
    }

    static Match classify(String rawMessage, Collection<String> knownPlayers) {
        if (rawMessage == null || knownPlayers == null || knownPlayers.isEmpty()) return null;
        String message = rawMessage.trim();
        if (message.isEmpty()) return null;

        List<String> names = new ArrayList<String>();
        for (String candidate : knownPlayers) {
            if (candidate == null) continue;
            String name = candidate.trim();
            if (!name.isEmpty() && !names.contains(name)) names.add(name);
        }
        names.sort(Comparator.comparingInt(String::length).reversed());

        for (String name : names) {
            Match match = matchPrefix(message, "<" + name + ">", name);
            if (match != null) return match;
            match = matchPrefix(message, "[" + name + "]", name);
            if (match != null) return match;
            for (String delimiter : DELIMITERS) {
                match = matchPrefix(message, name + delimiter, name);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static Match matchPrefix(String message, String prefix, String sender) {
        if (message.length() <= prefix.length()
                || !message.regionMatches(true, 0, prefix, 0, prefix.length())) return null;
        int start = prefix.length();
        boolean colonDelimiter = prefix.endsWith(":") || prefix.endsWith("：");
        while (start < message.length() && Character.isWhitespace(message.charAt(start))) start++;
        if ((!colonDelimiter && start == prefix.length()) || start >= message.length()) return null;
        String body = message.substring(start).trim();
        return body.isEmpty() ? null : new Match(sender, body);
    }

    static final class Match {
        final String sender;
        final String message;

        Match(String sender, String message) {
            this.sender = sender;
            this.message = message;
        }
    }
}
