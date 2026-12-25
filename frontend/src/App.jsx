import { useEffect, useRef, useState } from 'react'

const initialMessages = []

const EXAMPLE_QUESTIONS = [
  'What is RAG?',
  'What does this project do?',
  'What is a forward deployed engineer?',
]

function normalizeSources(sources) {
  if (!Array.isArray(sources)) return []
  return sources.filter((s) => s && (typeof s.source === 'string' || typeof s.url === 'string'))
}

const THEME_STORAGE_KEY = 'rag-chat-theme'
const WEB_ACCESS_STORAGE_KEY = 'rag-chat-web-access'
const MODEL_STORAGE_KEY = 'rag-chat-model'

function initialModel() {
  try {
    return localStorage.getItem(MODEL_STORAGE_KEY) || ''
  } catch {
    return ''
  }
}

function initialTheme() {
  return document.documentElement.dataset.theme === 'dark' ? 'dark' : 'light'
}

function initialWebAccess() {
  try {
    const saved = localStorage.getItem(WEB_ACCESS_STORAGE_KEY)
    if (saved === 'false') return false
  } catch {
    // Ignore storage errors (e.g. private browsing).
  }
  return true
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
  const [webAccess, setWebAccess] = useState(initialWebAccess)
  const [sessionId, setSessionId] = useState(createSessionId)
  const [sidebarOpen, setSidebarOpen] = useState(false)
  const [models, setModels] = useState([])
  const [model, setModel] = useState(initialModel)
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

  useEffect(() => {
    try {
      localStorage.setItem(WEB_ACCESS_STORAGE_KEY, String(webAccess))
    } catch {
      // Ignore storage errors (e.g. private browsing).
    }
  }, [webAccess])

  useEffect(() => {
    fetch('/api/rag/models')
      .then((response) => (response.ok ? response.json() : Promise.reject(new Error())))
      .then(({ defaultModel, models: names }) => {
        setModels(names)
        // Keep the saved choice only if that model is still installed.
        setModel((saved) =>
          names.includes(saved) ? saved : names.find((n) => n === defaultModel || n === `${defaultModel}:latest`) || '')
      })
      .catch(() => setModel(''))
  }, [])

  useEffect(() => {
    try {
      if (model) localStorage.setItem(MODEL_STORAGE_KEY, model)
    } catch {
      // Ignore storage errors (e.g. private browsing).
    }
  }, [model])

  // Stops the browser request and tells the server to stop working on it.
  function abortRequest() {
    const current = requestRef.current
    if (!current) return
    requestRef.current = null
    current.abort()
    fetch(`/api/rag/ask/${current.requestId}`, { method: 'DELETE' }).catch(() => {})
  }

  function cancelQuestion() {
    const text = requestRef.current?.question
    abortRequest()
    setLoading(false)
    // Put the question back so it can be edited or sent to another model.
    setQuestion((draft) => draft || text || '')
    setMessages((prev) => [...prev, { role: 'assistant', text: 'Question cancelled.' }])
  }

  useEffect(() => () => requestRef.current?.abort(), [])

  useEffect(() => {
    if (!sidebarOpen) return undefined
    function closeOnEscape(event) {
      if (event.key === 'Escape') setSidebarOpen(false)
    }
    window.addEventListener('keydown', closeOnEscape)
    return () => window.removeEventListener('keydown', closeOnEscape)
  }, [sidebarOpen])

  useEffect(() => {
    endRef.current?.scrollIntoView({ behavior: 'smooth' })
  }, [messages, loading])

  function askQuestion(e) {
    e.preventDefault()
    sendQuestion(question)
  }

  async function sendQuestion(text) {
    const trimmed = text.trim()
    if (!trimmed || loading) return

    const controller = new AbortController()
    controller.requestId = createSessionId()
    controller.question = trimmed
    requestRef.current = controller

    setError('')
    setQuestion('')
    setMessages((prev) => [...prev, { role: 'user', text: trimmed }])
    setLoading(true)

    try {
      const response = await fetch('/api/rag/ask', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ question: trimmed, webAccess, model: model || null, requestId: controller.requestId }),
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
          model,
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
    abortRequest()
    setMessages(initialMessages)
    setQuestion('')
    setError('')
    setLoading(false)
    setSessionId(createSessionId())
  }

  function goHome() {
    setSidebarOpen(false)
    document.getElementById('home')?.scrollIntoView({ behavior: 'smooth' })
  }

  const nextTheme = theme === 'dark' ? 'light' : 'dark'

  return (
    <div className="app">
      <header id="home" className="header">
        <div className="header-row">
          <div>
            <h1>Morris AI Chat</h1>
          </div>
          <div className="header-actions">
            <button
              type="button"
              className="header-button menu-toggle"
              onClick={() => setSidebarOpen((open) => !open)}
              aria-label={sidebarOpen ? 'Close navigation menu' : 'Open navigation menu'}
              aria-expanded={sidebarOpen}
              aria-controls="navigation-drawer"
              title="Open navigation menu"
            >
              <span aria-hidden="true">{sidebarOpen ? '×' : '☰'}</span>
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
      </header>

      <button
        type="button"
        className={`drawer-backdrop${sidebarOpen ? ' drawer-backdrop-open' : ''}`}
        aria-label="Close navigation menu"
        tabIndex={sidebarOpen ? 0 : -1}
        onClick={() => setSidebarOpen(false)}
      />
      <aside
        id="navigation-drawer"
        className={`navigation-drawer${sidebarOpen ? ' navigation-drawer-open' : ''}`}
        aria-label="Main navigation"
        aria-hidden={!sidebarOpen}
        inert={!sidebarOpen}
      >
        <div className="drawer-heading">
          <span>Navigation</span>
          <button
            type="button"
            className="drawer-close"
            onClick={() => setSidebarOpen(false)}
            aria-label="Close navigation menu"
          >
            ×
          </button>
        </div>
        <nav className="drawer-links">
          <a href="#home" onClick={goHome}>Home</a>
          <button
            type="button"
            onClick={() => {
              startNewSession()
              setSidebarOpen(false)
            }}
          >
            + New session
          </button>
        </nav>
      </aside>

      <main className="chat" aria-live="polite">
        {messages.length === 0 && !loading && (
          <section className="welcome">
            <h2>What would you like to know?</h2>
            <p>Ask about your documents or the web.</p>
            <div className="examples">
              {EXAMPLE_QUESTIONS.map((example) => (
                <button key={example} type="button" className="header-button" onClick={() => sendQuestion(example)}>
                  {example}
                </button>
              ))}
            </div>
          </section>
        )}
        {messages.map((message, index) => (
          <article key={index} className={`message ${message.role}`}>
            <div className="role">{message.role === 'user' ? 'You' : message.model ? `Assistant · ${message.model}` : 'Assistant'}</div>
            <p className="text">{message.text}</p>
            {message.sources?.length > 0 && (
              <details className="sources">
                <summary>{message.sources.length} source{message.sources.length === 1 ? '' : 's'}</summary>
                <ul>
                  {message.sources.map((source, sourceIndex) => (
                    <li key={sourceIndex}>
                      <div className="source-head">
                        <span className="source-name">
                          {source.url ? (
                            <a href={source.url} target="_blank" rel="noopener noreferrer">
                              {source.source || source.url}
                            </a>
                          ) : (
                            source.source
                          )}
                        </span>
                        <span className="source-meta">
                          {typeof source.score === 'number' && (
                            <span className="source-score">score {source.score.toFixed(3)}</span>
                          )}
                          <span className={`source-type ${source.type === 'web' ? 'source-type-web' : ''}`}>
                            {source.type === 'web' ? 'web' : 'document'}
                          </span>
                        </span>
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
            <div className="typing" role="status">Thinking<span></span><span></span><span></span></div>
          </article>
        )}
        <div ref={endRef} />
      </main>

      <form className="composer" onSubmit={askQuestion}>
        <label className="label" htmlFor="question">Question</label>
        <div className="composer-box">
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
          <div className="composer-tools">
            <button
              type="button"
              className={`header-button${webAccess ? ' header-button-active' : ''}`}
              onClick={() => setWebAccess((enabled) => !enabled)}
              aria-pressed={webAccess}
              title="Toggle internet access (hybrid search: vector DB + LangChain4j web pipeline)"
            >
              {webAccess ? '🌐 Web on' : '🌐 Web off'}
            </button>
          {models.length > 0 && (
            <label>
              Model{' '}
              <select className="header-button" value={model} onChange={(e) => setModel(e.target.value)}>
                {!model && <option value="">Server default</option>}
                {models.map((name) => <option key={name} value={name}>{name}</option>)}
              </select>
            </label>
          )}
          {loading ? (
            <button key="stop" className="send" type="button" onClick={cancelQuestion}>Stop</button>
          ) : (
            <button key="ask" className="send" type="submit" disabled={!question.trim()}>Ask</button>
          )}
          </div>
        </div>
        <div className="composer-meta">
          <span>
            Enter to send, Shift+Enter for a new line. {webAccess ? 'Hybrid (documents + web).' : 'Documents only.'}
          </span>
          <span className="session-id" title={`Session ${sessionId}`}>Session {sessionId.slice(0, 8)}</span>
          {error && <span className="error" role="alert">{error}</span>}
        </div>
      </form>
    </div>
  )
}
