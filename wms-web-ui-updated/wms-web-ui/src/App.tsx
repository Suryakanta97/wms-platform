import { BrowserRouter, Routes, Route } from 'react-router-dom'
import { Navbar } from './components/Navbar'
import { SupervisorControlTower } from './components/SupervisorControlTower'
import { RfHandheldScanner } from './components/RfHandheldScanner'

export default function App() {
  return (
    <BrowserRouter>
      <div className="app-layout">
        <Navbar />
        <main className="page-content">
          <Routes>
            <Route path="/" element={<SupervisorControlTower />} />
            <Route path="/supervisor" element={<SupervisorControlTower />} />
            <Route path="/scanner" element={<RfHandheldScanner />} />
          </Routes>
        </main>
      </div>
    </BrowserRouter>
  )
}
