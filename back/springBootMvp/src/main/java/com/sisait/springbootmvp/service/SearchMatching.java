package com.sisait.springbootmvp.service;

import tools.jackson.databind.JsonNode;

import java.text.Normalizer;
import java.util.Locale;

public class SearchMatching {

    record Match(int rank, String term){}

    static Match findBestMatch(JsonNode terms, String normalizedQuery){

        Match best = new Match(0, "");

        for(JsonNode term: terms){
            String originalTerm = term.asText();
            String normalizedTerm = normalize(originalTerm);

            if(normalizedTerm.equals(normalizedQuery)){
                return new Match(3, originalTerm);
            }

            if(normalizedTerm.startsWith(normalizedQuery) && best.rank() < 2){
                best = new Match(2, originalTerm);
            }else if(normalizedTerm.contains(normalizedQuery) && best.rank() <1){
                best = new Match(1, originalTerm);
            }
        }
        return best;
    }


    static String normalize(String text){

        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC);

        return normalized.toLowerCase(Locale.ROOT).replaceAll("(?U)\\s+", "");
    }
}
