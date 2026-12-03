import { useState } from 'react'
import {
    copilotApi,
    type CopilotActionProposal,
    type CopilotChatTurn,
} from '../api/gateway'

interface CopilotMessage {
    id: string
    role: 'user' | 'assistant'
    text: string
    reasoningMode?: string
    toolsInvoked?: string[]
    proposedActions?: CopilotActionProposal[]
    executedProposals?: Record<string, boolean>
}

interface Props {
    open: boolean
    onClose: () => void
    onActionExecuted: () => void
}

const QUICK_PROMPTS = [
    'Check wave build rules and any waves awaiting manual allocation',
    'Find GRADE_A inventory in Z-BULK with 15-lottable details',
    'Diagnose Module 30 print spool jobs and pick slips',
    'Where should 10 rolls of FAB-SJ-180GSM-GRG be put away?',
]

export function WarehouseCopilotDrawer({ open, onClose, onActionExecuted }: Props) {
    const [sessionId, setSessionId] = useState<string | undefined>(undefined)
    const [input, setInput] = useState('')
    const [sending, setSending] = useState(false)
    const [executingId, setExecutingId] = useState<string | null>(null)
    const [messages, setMessages] = useState<CopilotMessage[]>([
        {
            id: 'welcome',
            role: 'assistant',
            text: 'Supervisor Copilot ready. Ask about Wave Build rule failures, 15-lottable inventory, Suggested Location putaway, or Module 30 print jobs.',
        },
    ])

    if (!open) return null

    async function sendPrompt(promptText: string) {
        const trimmed = promptText.trim()
        if (!trimmed || sending) return

        const userMsg: CopilotMessage = {
            id: Math.random().toString(36).slice(2),
            role: 'user',
            text: trimmed,
        }
        const nextMessages = [...messages, userMsg]
        setMessages(nextMessages)
        setInput('')
        setSending(true)

        try {
            const history: CopilotChatTurn[] = nextMessages
                .filter((m) => m.id !== 'welcome')
                .slice(-8)
                .map((m) => ({ role: m.role, content: m.text }))

            const res = await copilotApi.chat({
                sessionId,
                message: trimmed,
                history,
            })

            setSessionId(res.sessionId)
            setMessages((prev) => [
                ...prev,
                {
                    id: Math.random().toString(36).slice(2),
                    role: 'assistant',
                    text: res.reply,
                    reasoningMode: res.reasoningMode,
                    toolsInvoked: res.toolsInvoked,
                    proposedActions: res.proposedActions,
                    executedProposals: {},
                },
            ])
        } catch (err: any) {
            setMessages((prev) => [
                ...prev,
                {
                    id: Math.random().toString(36).slice(2),
                    role: 'assistant',
                    text: `Copilot error: ${err.message}`,
                },
            ])
        } finally {
            setSending(false)
        }
    }

    async function handleApproveAction(messageId: string, proposal: CopilotActionProposal) {
        setExecutingId(proposal.proposalId)
        try {
            await copilotApi.executeAction({
                actionType: proposal.actionType,
                approvedByOperatorId: 'SUP_TOWER_01',
                parameters: proposal.parameters,
            })

            setMessages((prev) =>
                prev.map((m) =>
                    m.id === messageId
                        ? {
                            ...m,
                            executedProposals: {
                                ...(m.executedProposals ?? {}),
                                [proposal.proposalId]: true,
                            },
                        }
                        : m
                )
            )
            onActionExecuted()
        } catch (err: any) {
            setMessages((prev) => [
                ...prev,
                {
                    id: Math.random().toString(36).slice(2),
                    role: 'assistant',
                    text: `Action failed: ${err.message}`,
                },
            ])
        } finally {
            setExecutingId(null)
        }
    }

    return (
        <div
            style={{
                position: 'fixed',
                top: 56,
                right: 0,
                bottom: 0,
                width: 440,
                maxWidth: '95vw',
                background: 'var(--bg-secondary)',
                borderLeft: '1px solid var(--border)',
                boxShadow: '-8px 0 32px rgba(0,0,0,0.5)',
                zIndex: 180,
                display: 'flex',
                flexDirection: 'column',
            }}
        >
            {/* Header */}
            <div
                style={{
                    padding: '14px 18px',
                    borderBottom: '1px solid var(--border)',
                    display: 'flex',
                    justifyContent: 'space-between',
                    alignItems: 'center',
                    background: 'var(--bg-card)',
                }}
            >
                <div>
                    <div style={{ fontWeight: 700, fontSize: 14, color: 'var(--accent-light)' }}>
                        ✨ Warehouse AI Copilot
                    </div>
                    <div style={{ fontSize: 11, color: 'var(--text-muted)' }}>
                        Live Tool-Calling Supervisor Assistant
                    </div>
                </div>
                <button className="btn btn-outline btn-sm" onClick={onClose}>
                    ✕ Close
                </button>
            </div>

            {/* Suggested Prompts */}
            <div
                style={{
                    padding: '10px 14px',
                    borderBottom: '1px solid var(--border)',
                    display: 'flex',
                    gap: 6,
                    flexWrap: 'wrap',
                }}
            >
                {QUICK_PROMPTS.map((qp) => (
                    <button
                        key={qp}
                        className="btn btn-outline btn-sm"
                        style={{ fontSize: 11, textAlign: 'left' }}
                        onClick={() => sendPrompt(qp)}
                        disabled={sending}
                    >
                        {qp}
                    </button>
                ))}
            </div>

            {/* Chat Transcript */}
            <div
                style={{
                    flex: 1,
                    overflowY: 'auto',
                    padding: 14,
                    display: 'flex',
                    flexDirection: 'column',
                    gap: 12,
                }}
            >
                {messages.map((m) => (
                    <div
                        key={m.id}
                        style={{
                            alignSelf: m.role === 'user' ? 'flex-end' : 'flex-start',
                            maxWidth: '92%',
                            background: m.role === 'user' ? 'var(--accent)' : 'var(--bg-card)',
                            border: m.role === 'user' ? 'none' : '1px solid var(--border)',
                            borderRadius: 'var(--radius-md)',
                            padding: '10px 14px',
                            fontSize: 13,
                            color: m.role === 'user' ? '#fff' : 'var(--text-primary)',
                        }}
                    >
                        {m.toolsInvoked && m.toolsInvoked.length > 0 && (
                            <div style={{ display: 'flex', gap: 4, flexWrap: 'wrap', marginBottom: 6 }}>
                                {m.toolsInvoked.map((tool) => (
                                    <span key={tool} className="badge badge-blue" style={{ fontSize: 10 }}>
                    ⚙ {tool}
                  </span>
                                ))}
                            </div>
                        )}

                        <div style={{ whiteSpace: 'pre-wrap', lineHeight: 1.5 }}>{m.text}</div>

                        {/* Human-in-the-Loop Action Confirmation Cards */}
                        {m.proposedActions && m.proposedActions.length > 0 && (
                            <div style={{ marginTop: 10, display: 'flex', flexDirection: 'column', gap: 8 }}>
                                {m.proposedActions.map((prop) => {
                                    const done = Boolean(m.executedProposals?.[prop.proposalId])
                                    return (
                                        <div
                                            key={prop.proposalId}
                                            style={{
                                                background: 'var(--bg-primary)',
                                                border: '1px solid var(--warning)',
                                                borderRadius: 'var(--radius-sm)',
                                                padding: 10,
                                            }}
                                        >
                                            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                                                <strong style={{ fontSize: 12, color: 'var(--warning)' }}>{prop.title}</strong>
                                                <span className="badge badge-amber">{prop.riskLevel}</span>
                                            </div>
                                            <div style={{ fontSize: 11, color: 'var(--text-secondary)', margin: '4px 0 8px' }}>
                                                {prop.description}
                                            </div>
                                            <button
                                                className={`btn btn-sm ${done ? 'btn-outline' : 'btn-success'}`}
                                                disabled={done || executingId === prop.proposalId}
                                                onClick={() => handleApproveAction(m.id, prop)}
                                            >
                                                {done
                                                    ? '✓ Executed & Audited'
                                                    : executingId === prop.proposalId
                                                        ? 'Executing…'
                                                        : '✓ Approve & Execute'}
                                            </button>
                                        </div>
                                    )
                                })}
                            </div>
                        )}
                    </div>
                ))}
                {sending && (
                    <div style={{ fontSize: 12, color: 'var(--text-muted)' }}>
                        Inspecting live warehouse services…
                    </div>
                )}
            </div>

            {/* Input Bar */}
            <form
                onSubmit={(e) => {
                    e.preventDefault()
                    sendPrompt(input)
                }}
                style={{
                    padding: 12,
                    borderTop: '1px solid var(--border)',
                    display: 'flex',
                    gap: 8,
                    background: 'var(--bg-card)',
                }}
            >
                <input
                    className="form-input"
                    value={input}
                    onChange={(e) => setInput(e.target.value)}
                    placeholder="Ask about waves, 15-lottable stock, bins, printers..."
                />
                <button type="submit" className="btn btn-primary" disabled={sending || !input.trim()}>
                    Send
                </button>
            </form>
        </div>
    )
}