package com.example.rag.api;

import java.util.List;

public record AnswerResponse(String answer, List<Source> sources) {
}
