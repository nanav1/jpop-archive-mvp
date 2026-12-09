import { createRoot } from 'react-dom/client'
import App from './App.jsx'

// 시연용 개발 서버에서 StrictMode가 effect를 재실행해 외부 조회를 중복 요청하는 것을 피한다.
createRoot(document.getElementById('root')).render(<App />)
