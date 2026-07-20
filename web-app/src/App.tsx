import { useEffect, useRef, useState } from 'react';
import { Wifi, WifiOff, Battery, Crosshair, Map, Scan } from 'lucide-react';
import { io, Socket } from 'socket.io-client';
import QRCode from 'react-qr-code';
import { v4 as uuidv4 } from 'uuid';
import './index.css';

function App() {
  const videoRef = useRef<HTMLVideoElement>(null);
  const [connected, setConnected] = useState(false);
  const [roomId] = useState(() => uuidv4().substring(0, 8)); // ID de sala único de 8 caracteres
  const [serverUrl, setServerUrl] = useState("http://localhost:3001");
  const [hasVideo, setHasVideo] = useState(false);
  
  const socketRef = useRef<Socket | null>(null);
  const peerRef = useRef<RTCPeerConnection | null>(null);

  useEffect(() => {
    // Autodetect local IP instead of localhost if accessed over network
    const host = window.location.hostname;
    const url = `http://${host}:3001`;
    setServerUrl(url);

    // 1. Connect to signaling server
    socketRef.current = io(url);

    socketRef.current.on('connect', () => {
      setConnected(true);
      socketRef.current?.emit('join-room', roomId);
    });

    socketRef.current.on('disconnect', () => {
      setConnected(false);
    });

    // 2. WebRTC Setup for receiving video
    const pc = new RTCPeerConnection({
      iceServers: [
        { urls: 'stun:stun.l.google.com:19302' }
      ]
    });
    peerRef.current = pc;

    pc.ontrack = (event) => {
      if (videoRef.current) {
        videoRef.current.srcObject = event.streams[0];
        setHasVideo(true);
      }
    };

    socketRef.current.on('webrtc-signal', async (data) => {
      if (data.type === 'offer') {
        await pc.setRemoteDescription(new RTCSessionDescription(data.offer));
        const answer = await pc.createAnswer();
        await pc.setLocalDescription(answer);
        socketRef.current?.emit('webrtc-signal', { type: 'answer', answer, roomId });
      } else if (data.type === 'candidate') {
        await pc.addIceCandidate(new RTCIceCandidate(data.candidate));
      }
    });

    pc.onicecandidate = (event) => {
      if (event.candidate) {
        socketRef.current?.emit('webrtc-signal', {
          type: 'candidate',
          candidate: event.candidate,
          roomId
        });
      }
    };

    return () => {
      socketRef.current?.disconnect();
      pc.close();
    };
  }, [roomId]);

  return (
    <div style={{ width: '100vw', height: '100vh', position: 'relative' }}>
      
      {/* Background Video Stream */}
      <div style={{ position: 'absolute', inset: 0, backgroundColor: '#000', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
        <video 
          ref={videoRef}
          autoPlay 
          playsInline 
          muted 
          style={{ width: '100%', height: '100%', objectFit: 'cover', opacity: 0.8 }}
        />
        {/* Placeholder if no video */}
        {!hasVideo && (
          <div style={{ position: 'absolute', display: 'flex', flexDirection: 'column', alignItems: 'center', color: 'rgba(0, 240, 255, 0.8)', background: 'rgba(5, 11, 20, 0.9)', padding: '40px', borderRadius: '16px', border: '1px solid var(--primary-color)', zIndex: 10 }}>
            <Scan size={48} style={{ marginBottom: 16 }} />
            <p className="hud-text" style={{ marginBottom: '24px', fontSize: '1.2rem' }}>ESCANEA PARA VINCULAR</p>
            <div style={{ background: '#fff', padding: '16px', borderRadius: '8px' }}>
              <QRCode value={JSON.stringify({ s: serverUrl, r: roomId })} size={200} />
            </div>
            <p className="hud-text" style={{ marginTop: '24px', fontSize: '0.8rem', color: '#888' }}>ROOM ID: {roomId}</p>
          </div>
        )}
      </div>

      {/* HUD Overlay */}
      <div style={{ position: 'absolute', inset: 0, pointerEvents: 'none', padding: '24px', display: 'flex', flexDirection: 'column', justifyContent: 'space-between' }}>
        
        {/* Top Bar */}
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start' }}>
          <div className="glass-panel" style={{ padding: '12px 24px', display: 'flex', alignItems: 'center', gap: '16px' }}>
            <div>
              <h1 style={{ fontSize: '1.2rem', fontWeight: 600, letterSpacing: '2px', color: '#fff' }}>AGEO MIRROR</h1>
              <div className="hud-text" style={{ fontSize: '0.8rem', display: 'flex', alignItems: 'center', gap: '8px', marginTop: '4px' }}>
                <span style={{ 
                  display: 'inline-block', 
                  width: '8px', height: '8px', 
                  borderRadius: '50%', 
                  backgroundColor: connected ? 'var(--primary-color)' : 'var(--alert-color)',
                  boxShadow: `0 0 8px ${connected ? 'var(--primary-color)' : 'var(--alert-color)'}`
                }} />
                {connected ? 'LINK ESTABLISHED' : 'LINK LOST'}
              </div>
            </div>
          </div>

          <div className="glass-panel" style={{ padding: '12px 24px', display: 'flex', gap: '24px' }}>
            <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center' }}>
              {connected ? <Wifi color="var(--primary-color)" /> : <WifiOff color="var(--alert-color)" />}
              <span className="hud-text" style={{ fontSize: '0.7rem', marginTop: '4px' }}>SIGNAL</span>
            </div>
            <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center' }}>
              <Battery color="#fff" />
              <span className="hud-text" style={{ fontSize: '0.7rem', marginTop: '4px' }}>--%</span>
            </div>
          </div>
        </div>

        {/* Center Target (Aesthetic) */}
        <div style={{ position: 'absolute', top: '50%', left: '50%', transform: 'translate(-50%, -50%)', opacity: 0.3 }}>
          <Crosshair size={120} color="var(--primary-color)" strokeWidth={1} />
        </div>

        {/* Bottom Bar */}
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-end' }}>
          <div className="glass-panel" style={{ padding: '16px', display: 'flex', flexDirection: 'column', gap: '8px', minWidth: '200px' }}>
            <div className="hud-text" style={{ fontSize: '0.8rem', color: '#888' }}>TELEMETRY</div>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span className="hud-text">ALT:</span>
              <span className="hud-text" style={{ color: '#fff' }}>--- m</span>
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span className="hud-text">SPD:</span>
              <span className="hud-text" style={{ color: '#fff' }}>--- km/h</span>
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <span className="hud-text">DIST:</span>
              <span className="hud-text" style={{ color: '#fff' }}>--- m</span>
            </div>
          </div>

          <div className="glass-panel" style={{ padding: '16px', display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', width: '200px', height: '150px' }}>
            <Map size={32} color="#555" />
            <span className="hud-text" style={{ fontSize: '0.7rem', marginTop: '8px', color: '#555' }}>MAP UNAVAILABLE</span>
          </div>
        </div>

      </div>
    </div>
  );
}

export default App;
