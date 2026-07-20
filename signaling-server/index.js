const express = require('express');
const http = require('http');
const { Server } = require('socket.io');
const cors = require('cors');

const app = express();
app.use(cors());

const server = http.createServer(app);
const io = new Server(server, {
  cors: {
    origin: '*',
    methods: ['GET', 'POST']
  },
  allowEIO3: true // REQUERIDO para clientes Java/Android de Socket.io v2
});

io.on('connection', (socket) => {
  console.log(`Usuario conectado: ${socket.id}`);

  // Cuando el piloto (APK) se conecta y transmite
  socket.on('join-room', (roomId) => {
    socket.join(roomId);
    console.log(`Socket ${socket.id} se unió a la sala ${roomId}`);
  });

  // Relay de señales WebRTC (offer, answer, ice-candidate)
  socket.on('webrtc-signal', (data) => {
    // Reenvía la señal a la sala específica, excepto a quien la envió
    socket.to(data.roomId).emit('webrtc-signal', data);
  });

  socket.on('disconnect', () => {
    console.log(`Usuario desconectado: ${socket.id}`);
  });
});

const PORT = process.env.PORT || 3001;
server.listen(PORT, () => {
  console.log(`Servidor de Signaling corriendo en el puerto ${PORT}`);
});
