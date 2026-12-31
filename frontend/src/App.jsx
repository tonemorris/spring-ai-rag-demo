import { Fragment, useEffect, useRef, useState } from 'react'

const initialMessages = []

const EXAMPLE_QUESTIONS = [
  'What is RAG?',
  'What does this project do?',
  'What is a forward deployed engineer?',
]

function normalizeSources(sources) {
  if (!Array.isArray(sources)) return []
  return sources
    .filter((s) => s && (typeof s.source === 'string' || typeof s.url === 'string'))
    .map((s) => ({ ...s, downloadUrl: typeof s.downloadUrl === 'string' ? s.downloadUrl : null }))
}

function formatSize(bytes) {
  if (typeof bytes !== 'number' || bytes < 0) return ''
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

function parseCsvRow(line) {
  const cells = []
  let cell = ''
  let quoted = false
  for (let i = 0; i < line.length; i += 1) {
    const char = line[i]
    if (quoted) {
      if (char === '"' && line[i + 1] === '"') {
        cell += '"'
        i += 1
      } else if (char === '"') {
        quoted = false
      } else {
        cell += char
      }
    } else if (char === '"' && cell === '') {
      quoted = true
    } else if (char === ',') {
      cells.push(cell.trim())
      cell = ''
    } else {
      cell += char
    }
  }
  cells.push(cell.trim())
  return cells
}

function asksToCreateSpreadsheet(text) {
  return /\b(create|make|generate|build|produce|draft|put together)\b.*\b(spreadsheets?|excel|xlsx|csv|workbook|worksheet)\b/i.test(text || '')
}

function isCsvLine(line) {
  const trimmed = line.trim()
  if (!trimmed || trimmed.startsWith('#')) return false
  const commas = parseCsvRow(trimmed).length - 1
  if (commas < 1) return false
  if (!trimmed.includes('"') && commas < 2 && /,\s/.test(trimmed)) return false
  return !(/[.!?]$/.test(trimmed) && !trimmed.includes('"'))
}

function toCsvCell(value) {
  return /[",\r\n]/.test(value) ? `"${value.replace(/"/g, '""')}"` : value
}

// Models often answer with a Markdown table even when asked for CSV.
function extractMarkdownTable(text) {
  const rows = text.split(/\r?\n/)
    .map((line) => line.trim())
    .filter((line) => line.startsWith('|') && line.endsWith('|'))
    .map((line) => line.slice(1, -1).split('|').map((cell) => cell.trim()))
    .filter((row) => !row.every((cell) => /^:?-+:?$/.test(cell)))
  if (rows.length < 2 || rows[0].length < 2) return null
  return rows.map((row) => row.map(toCsvCell).join(',')).join('\r\n')
}

function extractCsvTable(text) {
  if (typeof text !== 'string') return null
  const markdown = extractMarkdownTable(text)
  if (markdown) return markdown
  const fenced = text.match(/```(?:csv|tsv)?\s*\n([\s\S]*?)```/i)
  // Small models often put blank lines between rows, so drop them.
  const lines = (fenced ? fenced[1] : text).split(/\r?\n/).filter((line) => line.trim())
  let start = -1
  for (let i = 0; i < lines.length - 1; i += 1) {
    if (isCsvLine(lines[i]) && isCsvLine(lines[i + 1])) {
      start = i
      break
    }
  }
  if (start < 0) return null
  const rows = []
  for (let i = start; i < lines.length && isCsvLine(lines[i]); i += 1) {
    // Quote amounts such as $11,676.97 so their comma doesn't split the cell.
    const line = lines[i].trim().replace(/(?<!")\$\d{1,3}(,\d{3})+(\.\d+)?/g, '"$&"')
    rows.push(parseCsvRow(line))
  }
  if (rows.length < 2) return null
  const columns = rows[0].length
  if (columns < 2) return null
  return rows
    .map((row) => Array.from({ length: columns }, (_, index) => {
      const value = row[index] ?? ''
      return /[",\r\n]/.test(value) ? `"${value.replace(/"/g, '""')}"` : value
    }).join(','))
    .join('\r\n')
}

function downloadCsvFile(csv, filename) {
  const url = URL.createObjectURL(new Blob([`\uFEFF${csv}\r\n`], { type: 'text/csv;charset=utf-8' }))
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
}

function DownloadButtons({ message, question, onDownloaded }) {
  if (message.downloaded) return null
  const wantsCsv = /\b(csv|comma[- ]separated|download|export|save|convert|spreadsheet|excel|xlsx)\b/i.test(question || '')
  const csv = wantsCsv ? extractCsvTable(message.text) : null
  // Only a file built from this answer, or one the user named, is offered.
  const downloads = csv ? [] : (message.downloads || [])
  if (downloads.length === 0 && !csv) return null
  return (
    <div className="downloads">
      <div className="downloads-heading">Download</div>
      <div className="downloads-list">
        {downloads.map((file) => (
          <a key={file.url} className="download-link" href={file.url} download={file.source} onClick={() => setTimeout(onDownloaded)}>
            <span aria-hidden="true">⬇</span>
            <span className="download-name">{file.source}</span>
            {typeof file.size === 'number' && <span className="download-size">{formatSize(file.size)}</span>}
          </a>
        ))}
        {csv && (
          <button
            type="button"
            className="download-link"
            onClick={() => {
              downloadCsvFile(csv, 'download.csv')
              onDownloaded()
            }}
          >
            <span aria-hidden="true">⬇</span>
            <span className="download-name">download.csv</span>
            <span className="download-size">CSV</span>
          </button>
        )}
      </div>
    </div>
  )
}

const THEME_STORAGE_KEY = 'rag-chat-theme'
const WEB_ACCESS_STORAGE_KEY = 'rag-chat-web-access'
const MODEL_STORAGE_KEY = 'rag-chat-model'
const SESSION_STORAGE_KEY = 'rag-chat-sessions'
const SESSION_PAGE_SIZE = 5

function dayLabel(timestamp) {
  const day = new Date(timestamp).toDateString()
  const yesterday = new Date()
  yesterday.setDate(yesterday.getDate() - 1)
  if (day === new Date().toDateString()) return 'Today'
  if (day === yesterday.toDateString()) return 'Yesterday'
  return 'Earlier'
}

function sessionTime(timestamp) {
  const options = dayLabel(timestamp) === 'Earlier' ? { month: 'short', day: 'numeric' } : { timeStyle: 'short' }
  return new Date(timestamp).toLocaleString([], options)
}

function createSession() {
  return { id: createSessionId(), title: 'New session', messages: [], updatedAt: Date.now() }
}

function loadSessionState() {
  try {
    const saved = JSON.parse(localStorage.getItem(SESSION_STORAGE_KEY) || 'null')
    if (saved && Array.isArray(saved.sessions)) {
      const sessions = saved.sessions.filter((session) =>
        session &&
        typeof session.id === 'string' &&
        Array.isArray(session.messages) &&
        Number.isFinite(session.updatedAt),
      )
      if (sessions.length > 0) {
        const activeSessionId = sessions.some((session) => session.id === saved.activeSessionId)
          ? saved.activeSessionId
          : sessions[0].id
        return { sessions, activeSessionId }
      }
    }
  } catch {
    // Start with an empty session if saved history is unavailable or invalid.
  }
  const session = createSession()
  return { sessions: [session], activeSessionId: session.id }
}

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

// Reads the newline-delimited JSON stream: calls onText with the text so far, returns the final response.
async function readAnswerStream(body, onText) {
  const reader = body.getReader()
  const decoder = new TextDecoder()
  let buffer = ''
  let text = ''
  for (;;) {
    const { value, done } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })
    const lines = buffer.split('\n')
    buffer = lines.pop() // keep the unfinished line for the next read
    for (const line of lines) {
      if (!line) continue
      const event = JSON.parse(line)
      if (event.type === 'error') throw new Error(event.message)
      if (event.type === 'done') return event.response
      text += event.text
      onText(text)
    }
  }
  throw new Error('The answer was cut off')
}

// Reveals text at a steady pace, so a burst from the network doesn't land on screen all at once.
function createTyper(show) {
  let target = ''
  let length = 0
  let timer = null
  let idle = []
  function stop() {
    clearInterval(timer)
    timer = null
    idle.forEach((resolve) => resolve())
    idle = []
  }
  function tick() {
    // Speeds up when far behind. Hidden tabs throttle timers, so show everything there.
    const step = document.hidden ? target.length : Math.max(2, Math.ceil((target.length - length) / 60))
    length = Math.min(target.length, length + step)
    show(target.slice(0, length))
    if (length === target.length) stop()
  }
  return {
    push(text) {
      target = text
      if (!timer) timer = setInterval(tick, 30)
    },
    // Resolves once everything received is on screen.
    done: () => (timer ? new Promise((resolve) => idle.push(resolve)) : Promise.resolve()),
    stop,
  }
}

function createSessionId() {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`
}

export default function App() {
  const [sessionState, setSessionState] = useState(loadSessionState)
  const [question, setQuestion] = useState('')
  const [loading, setLoading] = useState(false)
  const [streamingText, setStreamingText] = useState('')
  const [error, setError] = useState('')
  const [theme, setTheme] = useState(initialTheme)
  const [webAccess, setWebAccess] = useState(initialWebAccess)
  const [sidebarOpen, setSidebarOpen] = useState(false)
  const [models, setModels] = useState([])
  const [model, setModel] = useState(initialModel)
  const [modelsLoading, setModelsLoading] = useState(true)
  const [modelsError, setModelsError] = useState(false)
  const [modelsRetry, setModelsRetry] = useState(0)
  const [copiedIndex, setCopiedIndex] = useState(null)
  const [uploadStatus, setUploadStatus] = useState('')
  const [uploading, setUploading] = useState(false)
  const [visibleSessions, setVisibleSessions] = useState(SESSION_PAGE_SIZE)
  const [userName, setUserName] = useState(() => {
    try {
      return localStorage.getItem('rag-chat-user-name') || ''
    } catch {
      return ''
    }
  })
  const fileRef = useRef(null)
  const endRef = useRef(null)
  const answerRef = useRef(null)
  const requestRef = useRef(null)
  const { sessions, activeSessionId } = sessionState
  const activeSession = sessions.find((session) => session.id === activeSessionId) || sessions[0]
  const messages = activeSession?.messages || initialMessages
  const sessionId = activeSession?.id || ''
  const sortedSessions = [...sessions].sort((first, second) => second.updatedAt - first.updatedAt)

  function updateSessionMessages(id, update) {
    setSessionState((current) => ({
      ...current,
      sessions: current.sessions.map((session) => {
        if (session.id !== id) return session
        const nextMessages = update(session.messages)
        const firstQuestion = nextMessages.find((message) => message.role === 'user')?.text
        const title = firstQuestion
          ? `${firstQuestion.slice(0, 42)}${firstQuestion.length > 42 ? '…' : ''}`
          : session.title
        return { ...session, messages: nextMessages, title, updatedAt: Date.now() }
      }),
    }))
  }

  useEffect(() => {
    try {
      localStorage.setItem(SESSION_STORAGE_KEY, JSON.stringify(sessionState))
    } catch {
      // Keep the current session usable if browser storage is unavailable.
    }
  }, [sessionState])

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
    const controller = new AbortController()
    setModelsLoading(true)
    setModelsError(false)
    fetch('/api/rag/models', { signal: controller.signal })
      .then((response) => (response.ok ? response.json() : Promise.reject(new Error('Model list unavailable'))))
      .then(({ defaultModel, models: names }) => {
        const availableModels = Array.isArray(names) ? names : []
        setModels(availableModels)
        // Keep the saved choice only if that model is still installed.
        setModel((saved) =>
          availableModels.includes(saved)
            ? saved
            : availableModels.find((name) => name === defaultModel || name === `${defaultModel}:latest`) || '')
      })
      .catch((cause) => {
        if (cause.name !== 'AbortError') setModelsError(true)
      })
      .finally(() => {
        if (!controller.signal.aborted) setModelsLoading(false)
      })
    return () => controller.abort()
  }, [modelsRetry])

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
    current.typer?.stop()
    setStreamingText('')
    fetch(`/api/rag/ask/${current.requestId}`, { method: 'DELETE' }).catch(() => {})
  }

  async function copyQuestion(text, index) {
    // Fill the box first, so it works even if the clipboard is blocked.
    setQuestion(text)
    document.getElementById('question')?.focus()
    try {
      await navigator.clipboard.writeText(text)
      setCopiedIndex(index)
      setTimeout(() => setCopiedIndex(null), 1500)
    } catch {
      // Clipboard access can be blocked; the question is already in the box.
    }
  }

  async function uploadFiles(event) {
    const files = [...event.target.files]
    event.target.value = '' // lets the same file be chosen again
    if (files.length === 0) return
    setUploading(true)
    const uploadSessionId = activeSessionId
    const results = []
    for (const file of files) {
      setUploadStatus(`Uploading ${file.name}…`)
      const body = new FormData()
      body.append('file', file)
      try {
        const response = await fetch('/api/rag/documents/upload', { method: 'POST', body })
        if (!response.ok) throw new Error(response.status === 415 ? 'unsupported type' : `error ${response.status}`)
        results.push(`Added ${file.name}`)
        setSessionState((current) => ({
          ...current,
          sessions: current.sessions.map((session) => (session.id === uploadSessionId
            ? { ...session, attachments: [...new Set([...(session.attachments || []), file.name])] }
            : session)),
        }))
      } catch (err) {
        results.push(`Could not add ${file.name} (${err.message})`)
      }
    }
    setUploadStatus(results.join('. '))
    setUploading(false)
  }

  // Detaches the file from this session only; it stays in your stored documents.
  function removeAttachment(name) {
    setSessionState((current) => ({
      ...current,
      sessions: current.sessions.map((session) => (session.id === current.activeSessionId
        ? { ...session, attachments: (session.attachments || []).filter((item) => item !== name) }
        : session)),
    }))
    setUploadStatus('')
  }

  function cancelQuestion() {
    const text = requestRef.current?.question
    const requestSessionId = activeSessionId
    const partial = streamingText
    abortRequest()
    setLoading(false)
    // Put the question back so it can be edited or sent to another model.
    setQuestion((draft) => draft || text || '')
    updateSessionMessages(requestSessionId, (prev) => [...prev, { role: 'assistant', text: partial ? `${partial}\n\n(Stopped)` : 'Question cancelled.' }])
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
    // Follow an answer only until its first line reaches the top, so a long one can be read from the start.
    const answering = messages[messages.length - 1]?.role === 'assistant' || streamingText
    if (answering && answerRef.current?.getBoundingClientRect().top <= 0) return
    endRef.current?.scrollIntoView({ behavior: streamingText ? 'auto' : 'smooth' })
  }, [messages, loading, streamingText])

  function saveName(e) {
    e.preventDefault()
    const name = new FormData(e.currentTarget).get('name').trim()
    if (!name) return
    setUserName(name)
    try {
      localStorage.setItem('rag-chat-user-name', name)
    } catch {
      // Still greet them for this visit if storage is blocked.
    }
  }

  function askQuestion(e) {
    e.preventDefault()
    sendQuestion(question)
  }

  async function sendQuestion(text) {
    const trimmed = text.trim()
    if (!trimmed || loading) return

    const requestSessionId = activeSessionId
    const controller = new AbortController()
    controller.requestId = createSessionId()
    controller.question = trimmed
    requestRef.current = controller

    setError('')
    setQuestion('')
    updateSessionMessages(requestSessionId, (prev) => [...prev, { role: 'user', text: trimmed }])
    setLoading(true)
    setStreamingText('')

    try {
      const response = await fetch('/api/rag/ask/stream', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ question: trimmed, webAccess, model: model || null, requestId: controller.requestId, attachments: activeSession?.attachments || [] }),
        signal: controller.signal,
      })

      if (!response.ok) {
        const payload = await response.json().catch(() => null)
        const message = payload?.message || payload?.error || `Request failed (${response.status})`
        throw new Error(message)
      }

      controller.typer = createTyper((partial) => {
        if (requestRef.current === controller) setStreamingText(partial)
      })
      const payload = await readAnswerStream(response.body, controller.typer.push)
      await controller.typer.done()

      if (requestRef.current !== controller) return
      updateSessionMessages(requestSessionId, (prev) => [
        ...prev,
        {
          role: 'assistant',
          model,
          question: trimmed,
          text: payload?.answer || '(empty answer)',
          sources: normalizeSources(payload?.sources),
          downloads: Array.isArray(payload?.downloads) ? payload.downloads : [],
        },
      ])
    } catch (err) {
      controller.typer?.stop()
      if (requestRef.current !== controller || err?.name === 'AbortError') return
      setError(err instanceof Error ? err.message : 'Something went wrong')
    } finally {
      if (requestRef.current === controller) {
        requestRef.current = null
        setLoading(false)
        setStreamingText('')
      }
    }
  }

  function startNewSession() {
    abortRequest()
    setQuestion('')
    setError('')
    setLoading(false)
    const session = createSession()
    setSessionState((current) => ({
      sessions: [session, ...current.sessions],
      activeSessionId: session.id,
    }))
  }

  function selectSession(id) {
    if (id !== activeSessionId) {
      abortRequest()
      setQuestion('')
      setError('')
      setLoading(false)
      setSessionState((current) => ({ ...current, activeSessionId: id }))
    }
    setSidebarOpen(false)
  }

  function clearSessions() {
    if (!window.confirm('Clear all recent sessions? This cannot be undone.')) return
    abortRequest()
    setQuestion('')
    setError('')
    setLoading(false)
    setVisibleSessions(SESSION_PAGE_SIZE)
    const session = createSession()
    setSessionState({ sessions: [session], activeSessionId: session.id })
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
            <h1>AskMorris AI Assistant</h1>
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
        <div className="session-history">
          <h2>Recent sessions</h2>
          <div className="session-list">
            {sortedSessions.slice(0, visibleSessions).map((session, index) => {
              const label = dayLabel(session.updatedAt)
              const newGroup = index === 0 || label !== dayLabel(sortedSessions[index - 1].updatedAt)
              return (
                <Fragment key={session.id}>
                  {newGroup && <h3 className="session-day">{label}</h3>}
                  <button
                    type="button"
                    className={`session-item${session.id === activeSessionId ? ' session-item-active' : ''}`}
                    onClick={() => selectSession(session.id)}
                    aria-current={session.id === activeSessionId ? 'page' : undefined}
                    title={session.title}
                  >
                    <span className="session-title">{session.title}</span>
                    <time dateTime={new Date(session.updatedAt).toISOString()}>{sessionTime(session.updatedAt)}</time>
                  </button>
                </Fragment>
              )
            })}
          </div>
          <div className="session-actions">
            {sortedSessions.length > visibleSessions && (
              <>
                <button type="button" onClick={() => setVisibleSessions((count) => count + SESSION_PAGE_SIZE)}>
                  Show more
                </button>
                <button type="button" onClick={() => setVisibleSessions(Infinity)}>
                  Show all ({sortedSessions.length})
                </button>
              </>
            )}
            {visibleSessions > SESSION_PAGE_SIZE && sortedSessions.length > SESSION_PAGE_SIZE && (
              <button type="button" onClick={() => setVisibleSessions(SESSION_PAGE_SIZE)}>
                Show less
              </button>
            )}
            <button type="button" className="session-clear" onClick={clearSessions}>
              Clear history
            </button>
          </div>
        </div>
      </aside>

      <main className="chat" aria-live="polite">
        {messages.length === 0 && !loading && (
          <section className="welcome">
            <h2>{userName ? `Welcome, ${userName}! ` : ''}What would you like to know?</h2>
            {!userName && (
              <form onSubmit={saveName}>
                <input name="name" placeholder="Your name" aria-label="Your name" maxLength={50} autoComplete="given-name" />{' '}
                <button type="submit" className="header-button">Save</button>
              </form>
            )}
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
          <article key={index} ref={index === messages.length - 1 ? answerRef : null} className={`message ${message.role}`}>
            <div className="role">{message.role === 'user' ? 'You' : message.model ? `Assistant · ${message.model}` : 'Assistant'}</div>
            <p className="text">{message.text}</p>
            {message.role === 'assistant' && index === messages.length - 1 && (
              <DownloadButtons
                message={message}
                question={message.question || messages[index - 1]?.text}
                onDownloaded={() => setSessionState((current) => ({
                  ...current,
                  sessions: current.sessions.map((session) => (session.id === current.activeSessionId
                    ? { ...session, messages: session.messages.map((item, i) => (i === index ? { ...item, downloaded: true } : item)) }
                    : session)),
                }))}
              />
            )}
            {message.role === 'user' && (
              <div className="message-actions">
                <button
                  type="button"
                  onClick={() => copyQuestion(message.text, index)}
                  aria-label={copiedIndex === index ? 'Copied' : 'Copy question'}
                  title={copiedIndex === index ? 'Copied' : 'Copy question'}
                >
                  <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                    {copiedIndex === index ? (
                      <path d="M20 6 9 17l-5-5" />
                    ) : (
                      <>
                        <rect x="9" y="9" width="12" height="12" rx="2" />
                        <path d="M5 15H4a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1h10a1 1 0 0 1 1 1v1" />
                      </>
                    )}
                  </svg>
                </button>
              </div>
            )}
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
                          {source.downloadUrl && (
                            <a className="source-download" href={source.downloadUrl} download={source.source}>
                              ⬇ Download
                            </a>
                          )}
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
          <article ref={answerRef} className={`message assistant${streamingText ? '' : ' pending'}`} aria-busy="true">
            <div className="role">Assistant</div>
            {streamingText
              ? <p className="text">{streamingText}</p>
              : <div className="typing" role="status">Thinking<span></span><span></span><span></span></div>}
          </article>
        )}
        <div ref={endRef} />
      </main>

      <form className="composer" onSubmit={askQuestion}>
        <label className="label" htmlFor="question">Question</label>
        <div className="composer-box">
          {activeSession?.attachments?.length > 0 && (
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: '0.5rem', padding: '0.5rem' }}>
              {activeSession.attachments.map((name) => (
                <button
                  key={name}
                  type="button"
                  className="header-button"
                  onClick={() => removeAttachment(name)}
                  aria-label={`Remove attached file ${name}`}
                  title="Remove from this session"
                >
                  {name} <span aria-hidden="true">×</span>
                </button>
              ))}
            </div>
          )}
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
            <input ref={fileRef} type="file" multiple hidden accept=".txt,.md,.csv,.pdf,.docx,.xlsx,.xls" onChange={uploadFiles} />
            <button
              type="button"
              className="header-button"
              onClick={() => fileRef.current?.click()}
              disabled={uploading}
              aria-label="Upload files"
              title="Upload files (up to 10 MB each)"
            >
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                <path d="m21 11-9 9a6 6 0 0 1-8-8l9-9a4 4 0 0 1 6 6l-9 9a2 2 0 0 1-3-3l8-8" />
              </svg>
            </button>
            <button
              type="button"
              className={`header-button${webAccess ? ' header-button-active' : ''}`}
              onClick={() => setWebAccess((enabled) => !enabled)}
              aria-pressed={webAccess}
              title="Toggle internet access (hybrid search: vector DB + LangChain4j web pipeline)"
            >
              {webAccess ? '🌐 Web on' : '🌐 Web off'}
            </button>
            <label className="model-control">
              Model
              <select
                className="header-button"
                aria-label="Chat model"
                value={model}
                onChange={(event) => setModel(event.target.value)}
              >
                <option value="">Server default</option>
                {model && !models.includes(model) && <option value={model}>{model} (saved)</option>}
                {models.map((name) => <option key={name} value={name}>{name}</option>)}
                {!modelsLoading && models.length === 0 && !model && (
                  <option value="" disabled>No chat models found</option>
                )}
              </select>
              {modelsError && (
                <button
                  type="button"
                  className="header-button"
                  onClick={() => setModelsRetry((attempt) => attempt + 1)}
                  aria-label="Retry loading chat models"
                  title="Could not load available models. Retry."
                >
                  Retry
                </button>
              )}
            </label>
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
          {uploadStatus && <span className="upload-status" role="status">{uploadStatus}</span>}
          {error && <span className="error" role="alert">{error}</span>}
        </div>
      </form>
    </div>
  )
}
