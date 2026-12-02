import { useState } from 'react'
import { Link, useLocation } from 'react-router-dom'
import { getWmsContext, setWmsContext } from '../api/gateway'

const tabs = [
  { path: '/', label: 'Control Tower' },
  { path: '/scanner', label: 'RF Scanner' },
]

export function Navbar() {
  const location = useLocation()
  const initial = getWmsContext()
  const [tenantId, setTenantId] = useState(initial.tenantId)
  const [warehouseId, setWarehouseId] = useState(initial.warehouseId)

  function handleContextBlur() {
    setWmsContext(tenantId, warehouseId)
  }

  return (
    <nav className="top-nav">
      <div className="nav-brand">
        <div className="logo-icon">W</div>
        <span>WMS Platform</span>
      </div>

      <div className="nav-tabs">
        {tabs.map((tab) => {
          const isActive =
            tab.path === '/'
              ? location.pathname === '/' || location.pathname === '/supervisor'
              : location.pathname === tab.path
          return (
            <Link key={tab.path} to={tab.path}>
              <button className={`nav-tab ${isActive ? 'active' : ''}`}>
                {tab.label}
              </button>
            </Link>
          )
        })}
      </div>

      <div className="nav-status">
        <span className="status-dot" />
        <span>gateway :8080</span>
        <label style={{ marginLeft: 10, fontSize: 11, color: '#94a3b8', display: 'inline-flex', alignItems: 'center', gap: 4 }}>
          tenant:
          <input
            value={tenantId}
            onChange={(e) => setTenantId(e.target.value)}
            onBlur={handleContextBlur}
            onKeyDown={(e) => e.key === 'Enter' && handleContextBlur()}
            style={{
              background: '#0f1117',
              border: '1px solid #2e3348',
              borderRadius: 4,
              color: '#818cf8',
              fontSize: 11,
              fontWeight: 600,
              padding: '2px 6px',
              width: 125,
            }}
          />
        </label>
        <label style={{ fontSize: 11, color: '#94a3b8', display: 'inline-flex', alignItems: 'center', gap: 4 }}>
          warehouse:
          <input
            value={warehouseId}
            onChange={(e) => setWarehouseId(e.target.value)}
            onBlur={handleContextBlur}
            onKeyDown={(e) => e.key === 'Enter' && handleContextBlur()}
            style={{
              background: '#0f1117',
              border: '1px solid #2e3348',
              borderRadius: 4,
              color: '#22c55e',
              fontSize: 11,
              fontWeight: 600,
              padding: '2px 6px',
              width: 96,
            }}
          />
        </label>
      </div>
    </nav>
  )
}
