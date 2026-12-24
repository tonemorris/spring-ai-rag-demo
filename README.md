# Spring AI RAG Demo

A small Spring Boot application showing Retrieval Augmented Generation (RAG) with Spring AI and a local Ollama LLM. The app embeds text documents into a PostgreSQL `pgvector` store, retrieves relevant context for each question, and asks the chat model to answer using only that context.

## Stack

- Java 17
- Spring Boot 4.2.1
- Spring AI 2.1.1
- Ollama chat and embedding models (local)
- PostgreSQL + `pgvector` via Spring AI's `PgVectorStore`

## How it works

1. At startup, `DocumentSeeder` reads files from `src/main/resources/documents`, splits them into chunks with Spring AI's `TokenTextSplitter`, embeds each chunk with the configured embedding model, and writes them to `PgVectorStore` (backed by PostgreSQL). Plain text files (`*.txt`) are loaded as whole documents, small PDFs (`*.pdf`) are read with Spring AI's `PagePdfDocumentReader` (one document per page), and small Excel workbooks (`*.xlsx`) are read with Spring AI's `TikaDocumentReader`. Every chunk stores its source metadata plus `parent_document_id`, `chunk_index`, and `total_chunks`. Deterministic UUID IDs (based on parent + chunk index) and cleanup of previously seeded IDs keep restarts idempotent.
2. `POST /api/rag/ask` sends the question through a `ChatClient` configured with `QuestionAnswerAdvisor`.
3. The advisor performs a similarity search in pgvector, injects the matching documents into the prompt, and adds them to the response metadata.
4. The endpoint returns the generated answer along with the source excerpts that grounded it.

`POST /api/rag/documents` adds a document to the vector store at runtime. Because documents are stored in PostgreSQL, both seeded and runtime-added documents persist across application restarts.

## Prerequisites

1. Install and run [Ollama](https://ollama.com), then pull the models used by default:

```shell
ollama pull llama3.2
ollama pull nomic-embed-text
```

The app expects Ollama at `http://localhost:11434` by default.

2. Run PostgreSQL with the `pgvector` extension. The easiest local option is the included Docker Compose config (or the equivalent `docker run` command):

```shell
docker compose up -d
```

<details>
<summary>Equivalent docker run</summary>

```shell
docker run --name rag-pgvector \
  -e POSTGRES_DB=ragdb \
  -e POSTGRES_USER=postgres \
  -e POSTGRES_PASSWORD=postgres \
  -p 5432:5432 \
  -d pgvector/pgvector:pg16
```
</details>

The app is configured to initialize the vector store schema automatically (`spring.ai.vectorstore.pgvector.initialize-schema=true`).

## Configuration

`.env.example` lists all supported variables. You can override them in your shell:

```shell
export OLLAMA_BASE_URL=http://localhost:11434
export OLLAMA_CHAT_MODEL=llama3.2
export OLLAMA_EMBEDDING_MODEL=nomic-embed-text

export SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/ragdb
export SPRING_DATASOURCE_USERNAME=postgres
export SPRING_DATASOURCE_PASSWORD=postgres
```

Key environment variables:

| Variable | Default | Description |
| --- | --- | --- |
| `OLLAMA_BASE_URL` | `http://localhost:11434` | Base URL of the local Ollama server |
| `OLLAMA_CHAT_MODEL` | `llama3.2` | Ollama chat model used to generate answers |
| `OLLAMA_EMBEDDING_MODEL` | `nomic-embed-text` | Ollama model used to embed documents and questions |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://localhost:5432/ragdb` | PostgreSQL JDBC URL |
| `SPRING_DATASOURCE_USERNAME` | `postgres` | Database user |
| `SPRING_DATASOURCE_PASSWORD` | `postgres` | Database password |
| `PGVECTOR_INITIALIZE_SCHEMA` | `true` | Create the pgvector table/schema on startup if needed |
| `PGVECTOR_SCHEMA` | `public` | Schema for the vector table |
| `PGVECTOR_TABLE` | `vector_store` | Vector table name |
| `PGVECTOR_DIMENSIONS` | `768` | Embedding dimension (must match the embedding model; `nomic-embed-text` uses 768) |
| `PGVECTOR_DISTANCE_TYPE` | `COSINE_DISTANCE` | Similarity distance function |
| `RAG_TOP_K` | `4` | Maximum number of documents retrieved per question |
| `RAG_SIMILARITY_THRESHOLD` | `0.3` | Minimum similarity score for retrieved documents |
| `RAG_CHUNK_SIZE` | `600` | Target chunk size in tokens (`TokenTextSplitter`) |
| `RAG_CHUNK_OVERLAP` | `100` | Tokens shared between neighboring chunks |
| `RAG_SEED_DOCUMENTS` | `true` | Whether to load classpath documents at startup |

The default seed locations are `classpath:documents/*.txt`, `classpath:documents/*.pdf`, and `classpath:documents/*.xlsx` (configurable via `rag.documents[...]` / `rag.pdf-documents[...]` / `rag.excel-documents[...]`). For learning, drop a small PDF or Excel file into `src/main/resources/documents/` and restart the app.

> Note: if you change the embedding model, `PGVECTOR_DIMENSIONS`, or chunk settings (`RAG_CHUNK_SIZE` / `RAG_CHUNK_OVERLAP`), recreate the vector table (or point to a new table) so stored embeddings/chunks match the current configuration.

## Run

Start the backend:

```shell
./mvnw spring-boot:run
```

### React chat frontend (optional)

A small React chat UI lives in `frontend/` and posts questions to `POST /api/rag/ask` (so you don't need Postman).

```shell
cd frontend
npm install
npm run dev
```

Open http://localhost:5173. The Vite dev server proxies `/api` to `http://localhost:8080`, so keep the Spring Boot app running.

Use **+ New session** in the header to clear the conversation, dismiss any error, and start a fresh session (the short session ID in the composer changes). An in-flight question is cancelled when starting a new session.

Use the **Dark mode / Light mode** button in the header to switch themes. The choice is saved in `localStorage`; on the first visit the app follows your system `prefers-color-scheme` setting.

Run the tests (no live model or database calls required):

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
├── config       # ChatClient, advisor, and properties (vector store auto-configured by pgvector starter)
├── document     # Startup document loader
└── rag          # RAG service used by the controller

src/main/resources/documents
├── monthly-bills.xlsx
├── pdf-loading.pdf
├── rag.txt
├── spring-ai.txt
└── this-project.txt
```
