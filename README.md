# Spring AI RAG Demo

A small Spring Boot application showing Retrieval Augmented Generation (RAG) with Spring AI and an OpenAI model. The app embeds text documents into an in-memory vector store, retrieves relevant context for each question, and asks the chat model to answer using only that context.

## Stack

- Java 17
- Spring Boot 4.2.1
- Spring AI 2.1.1
- OpenAI chat and embedding models
- `SimpleVectorStore` for a zero-setup in-memory vector database

## How it works

1. At startup, `DocumentSeeder` reads files from `src/main/resources/documents`, embeds them with the configured embedding model, and writes them to `SimpleVectorStore`.
2. `POST /api/rag/ask` sends the question through a `ChatClient` configured with `QuestionAnswerAdvisor`.
3. The advisor performs a similarity search, injects the matching documents into the prompt, and adds them to the response metadata.
4. The endpoint returns the generated answer along with the source excerpts that grounded it.

`POST /api/rag/documents` adds a document to the store at runtime. Because the store is in memory, runtime additions and the seeded documents are reset when the application restarts.

## Configuration

Set your API key before starting the app. `.env.example` lists all supported variables.

```shell
export OPENAI_API_KEY=your-key-here
```

Optional environment variables:

| Variable | Default | Description |
| --- | --- | --- |
| `OPENAI_CHAT_MODEL` | `gpt-4o-mini` | Chat model used to generate answers |
| `OPENAI_EMBEDDING_MODEL` | `text-embedding-3-small` | Model used to embed documents and questions |
| `RAG_TOP_K` | `4` | Maximum number of documents retrieved per question |
| `RAG_SIMILARITY_THRESHOLD` | `0.3` | Minimum similarity score for retrieved documents |
| `RAG_SEED_DOCUMENTS` | `true` | Whether to load classpath documents at startup |

## Run

```shell
./mvnw spring-boot:run
```

Run the tests without making model calls:

```shell
./mvnw test
```

## API

Ask a question:

```shell
curl -sS http://localhost:8080/api/rag/ask \
  -H 'Content-Type: application/json' \
  -d '{"question":"What is RAG?"}'
```

Example response:

```json
{
  "answer": "RAG grounds a language model answer in external documents...",
  "sources": [
    {
      "source": "rag.txt",
      "excerpt": "Retrieval Augmented Generation, or RAG, grounds a language model answer...",
      "score": 0.8123
    }
  ]
}
```

Add a document:

```shell
curl -sS http://localhost:8080/api/rag/documents \
  -H 'Content-Type: application/json' \
  -d '{"source":"notes.txt","text":"Penguins are flightless birds found mainly in the Southern Hemisphere."}'
```

Then ask about it:

```shell
curl -sS http://localhost:8080/api/rag/ask \
  -H 'Content-Type: application/json' \
  -d '{"question":"Where are penguins found?"}'
```

## Project layout

```text
src/main/java/com/example/rag
├── api          # REST controller and request/response records
├── config       # Vector store, ChatClient, advisor, and properties
├── document     # Startup document loader
└── rag          # RAG service used by the controller

src/main/resources/documents
├── rag.txt
├── spring-ai.txt
└── this-project.txt
```
