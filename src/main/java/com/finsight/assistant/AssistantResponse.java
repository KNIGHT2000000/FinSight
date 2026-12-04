package com.finsight.assistant;

import java.util.List;

/**
 * Response body for POST /api/v1/assistant/query.
 */
public class AssistantResponse {

    private final String       answer;
    private final String       suggestedRule;       // nullable
    private final List<String> retrievedSources;
    private final String       disclaimer;
    private final List<String> unverifiedCitations;

    public AssistantResponse(String answer,
                              String suggestedRule,
                              List<String> retrievedSources,
                              String disclaimer) {
        this(answer, suggestedRule, retrievedSources, disclaimer, List.of());
    }

    public AssistantResponse(String answer,
                              String suggestedRule,
                              List<String> retrievedSources,
                              String disclaimer,
                              List<String> unverifiedCitations) {
        this.answer              = answer;
        this.suggestedRule       = suggestedRule;
        this.retrievedSources    = retrievedSources;
        this.disclaimer          = disclaimer;
        this.unverifiedCitations = unverifiedCitations != null ? unverifiedCitations : List.of();
    }

    public String       getAnswer()              { return answer; }
    public String       getSuggestedRule()       { return suggestedRule; }
    public List<String> getRetrievedSources()    { return retrievedSources; }
    public String       getDisclaimer()          { return disclaimer; }
    public List<String> getUnverifiedCitations() { return unverifiedCitations; }
}
