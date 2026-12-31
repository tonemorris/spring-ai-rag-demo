# AskMorris AI Assistant: Spring AI RAG Demo

A small Spring Boot application showing **hybrid RAG** with Spring AI and a local Ollama LLM. By default, the app stores relational data in H2 and embeddings in an in-memory vector store; PostgreSQL `pgvector` is available for persistent vector storage. It also uses a **LangChain4j RAG pipeline** to orchestrate internet research (query → web search → automatic page fetch → content injection). Neither the user nor the model ever has to supply a web address: URLs are discovered from search results inside the pipeline.

## Features

- Answers from local text, PDF and Excel documents, with source excerpts
- Falls back to web research when no local document matches
- Lets you pick any installed Ollama chat model for each question
- **Stop** button to cancel a question in progress
- File upload from the chat box
- Copy button on each question
- React chat UI with example questions, New session and dark/light modes

## Stack

- Java 17
- Spring Boot 4.2.1
- Spring AI 2.1.1 (`VectorStore` retrieval and `ChatClient` chat)
- LangChain4j 1.25.0 (`DefaultRetrievalAugmentor`, `WebSearchEngine`, `ContentRetriever` for the web pipeline)
- Ollama chat and embedding models (local)
- H2 for local relational data; optional PostgreSQL + `pgvector` via Spring AI's `PgVectorStore`
- Java `RestClient` + jsoup for outbound web search/page fetching (no MCP server required)

## How it works

1. At startup, `DocumentSeeder` reads files from `src/main/resources/documents`, splits them into chunks with Spring AI's `TokenTextSplitter`, embeds each chunk with the configured embedding model, and writes them to the selected vector store. The default `SimpleVectorStore` keeps vectors in memory; choose PostgreSQL + `pgvector` for persistence across restarts. Plain text files (`*.txt`) are loaded as whole documents, small PDFs (`*.pdf`) are read with Spring AI's `PagePdfDocumentReader` (one document per page), and small Excel workbooks (`*.xlsx`) are read with Spring AI's `TikaDocumentReader`. Every chunk stores its source metadata plus `parent_document_id`, `chunk_index`, and `total_chunks`. Deterministic UUID IDs (based on parent + chunk index) and cleanup of previously seeded IDs keep restarts idempotent.
2. For each `POST /api/rag/ask`, `RagService` searches the selected vector store using only the original question and the configured top-K and similarity threshold.
3. If local documents match, they are sent to the Spring AI `ChatClient` as context and web search is skipped. If there are no local matches and web access is enabled, the LangChain4j `WebResearchPipeline` searches the web, fetches the top result pages, and adds their content to the question. No URL is requested from the user or the model. With web access disabled, only local retrieval is used.
4. The endpoint returns the generated answer along with the excerpts and sources used from local documents or web research.

`POST /api/rag/documents` adds a document to the vector store at runtime. The default in-memory vector store is reset on restart; PostgreSQL + `pgvector` persists seeded and runtime-added documents.

> Web safety: `WebPageFetcher` only allows public `http(s)` URLs, rejects loopback/private/link-local addresses, caps page size, and re-validates every redirect (max 3). URLs come only from search results. If a search provider fails or rate-limits, the pipeline returns an empty result instead of failing the request, so local vector context still works.

## Prerequisites

1. Install and run [Ollama](https://ollama.com), then pull the models used by default:

```shell
ollama pull llama3.2
ollama pull nomic-embed-text
```

The app expects Ollama at `http://localhost:11434` by default.

2. H2 is used by default for local relational data, with the console available at `/h2-console`. To use persistent PostgreSQL vector storage instead, run PostgreSQL with the `pgvector` extension. The easiest option is the included Docker Compose config (or the equivalent `docker run` command):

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

When using PostgreSQL, set `RAG_VECTOR_STORE=pgvector` and configure `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, and `SPRING_DATASOURCE_PASSWORD`. The app initializes the pgvector schema automatically by default.

## Configuration

`.env.example` lists all supported variables. You can override them in your shell:

```shell
export OLLAMA_BASE_URL=http://localhost:11434
export OLLAMA_CHAT_MODEL=llama3.2
export OLLAMA_EMBEDDING_MODEL=nomic-embed-text

# Optional PostgreSQL + pgvector configuration
export RAG_VECTOR_STORE=pgvector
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
| `RAG_VECTOR_STORE` | `memory` | Vector store: `memory` (local default) or `pgvector` |
| `SPRING_DATASOURCE_URL` | `jdbc:h2:file:./data/ragdb` | JDBC URL; use a PostgreSQL URL when selecting `pgvector` |
| `SPRING_DATASOURCE_USERNAME` | `sa` | Database user |
| `SPRING_DATASOURCE_PASSWORD` | empty | Database password |
| `SPRING_H2_CONSOLE_ENABLED` | `true` | Enable the H2 console at `/h2-console` |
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

### Hybrid web access

| Variable | Default | Description |
| --- | --- | --- |
| `RAG_WEB_ENABLED` | `true` | Register the LangChain4j web pipeline at startup (`false` disables all outbound web calls) |
| `RAG_WEB_PROVIDER` | `auto` | Search backend: `auto`, `tavily`, `brave`, `wikipedia`, `google-news`, or `duckduckgo` |
| `TAVILY_API_KEY` | _(unset)_ | Tavily Search API key (used when set in `auto` mode) |
| `BRAVE_API_KEY` | _(unset)_ | Brave Web Search API key (used when `TAVILY_API_KEY` is unset) |
| `RAG_WEB_MAX_RESULTS` | `5` | Maximum search results returned per query (1–10) |
| `RAG_WEB_MAX_PAGES_TO_FETCH` | `2` | Number of top result URLs automatically fetched in full (remaining results use snippets) |
| `RAG_WEB_TIMEOUT` | `8s` | HTTP connect/read timeout for outbound REST calls |
| `RAG_WEB_MAX_PAGE_CHARACTERS` | `8000` | Maximum plain-text characters read from each fetched page |
| `TAVILY_URL` / `BRAVE_URL` / `GOOGLE_NEWS_URL` / `WIKIPEDIA_URL` / `YAHOO_SEARCH_URL` / `CNBC_QUOTE_URL` / `DUCKDUCKGO_URL` | provider defaults | Override the search REST endpoints if needed |

With `RAG_WEB_PROVIDER=auto`, the app selects Tavily if `TAVILY_API_KEY` is set, otherwise Brave if `BRAVE_API_KEY` is set, otherwise a no-key composite that combines Wikipedia search, Google News RSS, and a live stock-quote lookup (Yahoo symbol resolution + CNBC quote API) for price questions. In addition, a LangChain4j `ContentRetriever` queries ESPN's public scoreboard REST API for live sports schedules and scores (league and date inferred from the question, e.g. "NBA schedule for Christmas Day") so current game lists aren't lost to news-rate-limits or stale Wikipedia articles. This works without any API key; set `TAVILY_API_KEY` or `BRAVE_API_KEY` to use a full web index instead. `duckduckgo` remains available as an explicit option but often returns a bot challenge to server-side requests.

The default seed locations are `classpath:documents/*.txt`, `classpath:documents/*.pdf`, and `classpath:documents/*.xlsx` (configurable via `rag.documents[...]` / `rag.pdf-documents[...]` / `rag.excel-documents[...]`). For learning, drop a small PDF or Excel file into `src/main/resources/documents/` and restart the app.

> Note: if you change the embedding model, `PGVECTOR_DIMENSIONS`, or chunk settings (`RAG_CHUNK_SIZE` / `RAG_CHUNK_OVERLAP`), recreate the vector table (or point to a new table) so stored embeddings/chunks match the current configuration.

## Run

Start the backend:

```shell
./mvnw spring-boot:run
```

To build an executable JAR with the React UI bundled and run it on port 8080:

```shell
./mvnw clean package
java -jar target/rag-demo-0.0.1-SNAPSHOT.jar
```

The build copies the frontend into the JAR; building alone does not start the server. Restart an already-running app after rebuilding to load the new JAR.

### React chat frontend development server (optional)

A small React chat UI lives in `frontend/` and is also bundled into the executable JAR. To run the Vite development server with hot reload instead, use:

```shell
cd frontend
npm install
npm run dev
```

Open http://localhost:5173. The Vite dev server proxies `/api` to `http://localhost:8080`, so keep the Spring Boot app running.

Use the **🌐 Web on / Web off** button in the input box to toggle internet access (saved in `localStorage`, on by default). The app always searches your documents first. With **Web on**, it searches the web only when no document matches; with **Web off**, it never searches the web. If retrieval finds nothing to use, the model may answer from its own training knowledge and is instructed to say so.

Use the **Model** menu to choose which installed Ollama model answers. Run `ollama pull <model>` and refresh the page to add one. Models with `embed` in their name are hidden.

While a question is running, **Stop** replaces **Ask**. It cancels the browser request, asks the server to interrupt the work, and puts your question back in the input box.

On an empty chat, click one of the example questions to send it.

Click the paperclip to upload `.txt`, `.md`, `.csv`, `.pdf`, `.docx`, `.xlsx` or `.xls` files (up to 10 MB each). Uploads are stored in pgvector and persist across restarts. Uploading a file with the same name replaces the earlier upload. There is no authentication, so keep the app local.

To copy a question, hover over it and click the icon in its top left corner.

Use **+ New session** in the header to clear the conversation and start fresh. A question in progress is cancelled.

Use the **Dark mode / Light mode** button in the header to switch themes. The choice is saved in `localStorage`; on the first visit the app follows your system `prefers-color-scheme` setting.

Run the tests (no live model or database calls required):

```shell
./mvnw test
```

## API

Ask a question (hybrid web access is on by default; set `"webAccess": false` for documents-only):

```shell
curl -sS http://localhost:8080/api/rag/ask \
  -H 'Content-Type: application/json' \
  -d '{"question":"What is the latest Spring AI release?","webAccess":true}'
```

Example response:

```json
{
  "answer": "The latest Spring AI release is 2.1.1...",
  "sources": [
    {
      "source": "spring-ai.txt",
      "excerpt": "Spring AI provides portable abstractions for model calling...",
      "score": 0.8123,
      "url": null,
      "type": "document",
      "downloadUrl": null
    },
    {
      "source": "Spring AI Reference",
      "excerpt": "Spring AI 2.1.1 requires Java 17 or later...",
      "score": null,
      "url": "https://docs.spring.io/spring-ai/reference/",
      "type": "web",
      "downloadUrl": null
    }
  ],
  "downloads": []
}
```

Optional request fields are `model` (an installed Ollama model) and `requestId` (any unique string, needed to cancel).

List installed chat models, or cancel a running question:

```shell
curl -sS http://localhost:8080/api/rag/models

curl -sS -X DELETE http://localhost:8080/api/rag/ask/YOUR_REQUEST_ID
```

Upload a file:

```shell
curl -sS http://localhost:8080/api/rag/documents/upload -F "file=@notes.txt"
```

Downloading spreadsheets and other local files:

When a question asks to download a spreadsheet (for example, "Download the spreadsheet" or "Download monthly-bills.xlsx"), `/api/rag/ask` returns matching files in `downloads` and attach a `downloadUrl` to document sources. The React frontend shows a **Download** button for those files. If the answer itself contains a CSV table (for example, "pull the values from my 2015 vanguard statement into a csv format so I can download"), the frontend also shows a **Download CSV** button that saves the table as a `.csv` file. Uploaded files are stored in `rag.upload-dir` (default `${java.io.tmpdir}/askmorris-uploads`) so they can be downloaded later; seeded files are served from `src/main/resources/documents`.

```shell
curl -sS http://localhost:8080/api/rag/documents
curl -OJ http://localhost:8080/api/rag/documents/monthly-bills.xlsx/download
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
├── config       # ChatClient and properties (vector store auto-configured by pgvector starter)
├── document     # Startup document loader
├── rag          # Hybrid RAG service used by the controller
└── web          # LangChain4j web pipeline, WebSearchEngine adapter, REST clients, and page fetcher

src/main/resources/documents
├── fde.txt
├── pdf-loading.pdf
├── rag.txt
├── spring-ai.txt
└── this-project.txt
```
