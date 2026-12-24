import { useEffect, useRef, useState } from 'react'

const initialMessages = [
  {
    role: 'assistant',
    text: 'Ask a question about the documents loaded into the RAG demo. Answers will include the source excerpts used for context.',
  },
]

function normalizeSources(sources) {
  if (!Array.isArray(sources)) return []
  return sources.filter((s) => s && typeof s.source === 'string')
}

const THEME_STORAGE_KEY = 'rag-chat-theme'

function initialTheme() {
  return document.documentElement.dataset.theme === 'dark' ? 'dark' : 'light'
}

function createSessionId() {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`
}

export default function App() {
  const [messages, setMessages] = useState(initialMessages)
  const [question, setQuestion] = useState('')
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const [theme, setTheme] = useState(initialTheme)
  const [sessionId, setSessionId] = useState(createSessionId)
  const endRef = useRef(null)
  const requestRef = useRef(null)

  useEffect(() => {
    document.documentElement.dataset.theme = theme
    try {
      localStorage.setItem(THEME_STORAGE_KEY, theme)
    } catch {
      // Ignore storage errors (e.g. private browsing).
    }
  }, [theme])

  useEffect(() => () => requestRef.current?.abort(), [])

  useEffect(() => {
    endRef.current?.scrollIntoView({ behavior: 'smooth' })
  }, [messages, loading])

  async function askQuestion(e) {
    e.preventDefault()
    const trimmed = question.trim()
    if (!trimmed || loading) return

    const controller = new AbortController()
    requestRef.current = controller

    setError('')
    setQuestion('')
    setMessages((prev) => [...prev, { role: 'user', text: trimmed }])
    setLoading(true)

    try {
      const response = await fetch('/api/rag/ask', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ question: trimmed }),
        signal: controller.signal,
      })

      const payload = await response.json().catch(() => null)
      if (!response.ok) {
        const message = payload?.message || payload?.error || `Request failed (${response.status})`
        throw new Error(message)
      }

      setMessages((prev) => [
        ...prev,
        {
          role: 'assistant',
          text: payload?.answer || '(empty answer)',
          sources: normalizeSources(payload?.sources),
        },
      ])
    } catch (err) {
      if (requestRef.current !== controller || err?.name === 'AbortError') return
      setError(err instanceof Error ? err.message : 'Something went wrong')
    } finally {
      if (requestRef.current === controller) {
        requestRef.current = null
        setLoading(false)
      }
    }
  }

  function startNewSession() {
    requestRef.current?.abort()
    requestRef.current = null
    setMessages(initialMessages)
    setQuestion('')
    setError('')
    setLoading(false)
    setSessionId(createSessionId())
  }

  const nextTheme = theme === 'dark' ? 'light' : 'dark'

  return (
    <div className="app">
      <header className="header">
        <div className="header-row">
          <div>
            <p className="eyebrow">Spring AI + pgvector</p>
            <h1>Morris AI Chat</h1>
          </div>
          <div className="header-actions">
            <button
              type="button"
              className="header-button"
              onClick={startNewSession}
              title="Clear the conversation and start a new session"
            >
              + New session
            </button>
            <button
              type="button"
              className="header-button"
              onClick={() => setTheme(nextTheme)}
              aria-label={`Switch to ${nextTheme} mode`}
              aria-pressed={theme === 'dark'}
              title={`Switch to ${nextTheme} mode`}
            >
              {theme === 'dark' ? '☀ Light mode' : '☾ Dark mode'}
            </button>
          </div>
        </div>
        <p className="subhead">
          A small React frontend for the local RAG demo. Start the Spring Boot API, then ask a question.
        </p>
      </header>

      <main className="chat" aria-live="polite">
        {messages.map((message, index) => (
          <article key={index} className={`message ${message.role}`}>
            <div className="role">{message.role === 'user' ? 'You' : 'Assistant'}</div>
            <p className="text">{message.text}</p>
            {message.sources?.length > 0 && (
              <details className="sources">
                <summary>{message.sources.length} source{message.sources.length === 1 ? '' : 's'}</summary>
                <ul>
                  {message.sources.map((source, sourceIndex) => (
                    <li key={sourceIndex}>
                      <div className="source-head">
                        <span className="source-name">{source.source}</span>
                        {typeof source.score === 'number' && (
                          <span className="source-score">score {source.score.toFixed(3)}</span>
                        )}
                      </div>
                      {source.excerpt && <p className="source-excerpt">{source.excerpt}</p>}
                    </li>
                  ))}
                </ul>
              </details>
            )}
          </article>
        ))}
        {loading && (
          <article className="message assistant pending">
            <div className="role">Assistant</div>
            <p className="text">Thinking…</p>
          </article>
        )}
        <div ref={endRef} />
      </main>

      <form className="composer" onSubmit={askQuestion}>
        <label className="label" htmlFor="question">Question</label>
        <div className="composer-row">
          <textarea
            id="question"
            className="input"
            rows={2}
            value={question}
            onChange={(e) => setQuestion(e.target.value)}
            placeholder="e.g. What is RAG?"
            onKeyDown={(e) => {
              if (e.key === 'Enter' && !e.shiftKey) {
                e.preventDefault()
                e.currentTarget.form?.requestSubmit()
              }
            }}
          />
          <button className="send" type="submit" disabled={loading || !question.trim()}>
            {loading ? 'Asking…' : 'Ask'}
          </button>
        </div>
        <div className="composer-meta">
          <span>Enter to send, Shift+Enter for a new line.</span>
          <span className="session-id" title={`Session ${sessionId}`}>Session {sessionId.slice(0, 8)}</span>
          {error && <span className="error" role="alert">{error}</span>}
        </div>
      </form>
    </div>
  )
}
