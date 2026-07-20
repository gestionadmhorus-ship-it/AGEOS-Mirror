package com.ageos.mirror

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.util.Log
import io.socket.client.IO
import io.socket.client.Socket
import org.json.JSONObject
import org.webrtc.*

class WebRTCManager(
    private val context: Context,
    private val serverUrl: String,
    private val roomId: String,
    private val role: Role = Role.TRANSMITTER
) {
    enum class Role {
        TRANSMITTER,
        RECEIVER
    }

    private var peerConnectionFactory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var eglBaseContext: EglBase.Context = EglBase.create().eglBaseContext
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private var videoCapturer: VideoCapturer? = null
    private var socket: Socket? = null
    
    // Receiver specifics
    private var remoteSurfaceViewRenderer: SurfaceViewRenderer? = null
    private var onStreamReceived: (() -> Unit)? = null

    var onStateChange: ((String) -> Unit)? = null

    init {
        initWebRTC()
        connectSignaling()
    }

    private fun initWebRTC() {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context)
                .setEnableInternalTracer(true)
                .createInitializationOptions()
        )

        val options = PeerConnectionFactory.Options()
        val defaultVideoEncoderFactory = DefaultVideoEncoderFactory(eglBaseContext, true, true)
        val defaultVideoDecoderFactory = DefaultVideoDecoderFactory(eglBaseContext)

        peerConnectionFactory = PeerConnectionFactory.builder()
            .setOptions(options)
            .setVideoEncoderFactory(defaultVideoEncoderFactory)
            .setVideoDecoderFactory(defaultVideoDecoderFactory)
            .createPeerConnectionFactory()
    }

    private fun connectSignaling() {
        socket = IO.socket(serverUrl)
        socket?.connect()

        socket?.on(Socket.EVENT_CONNECT) {
            Log.d("WebRTCManager", "Socket conectado")
            socket?.emit("join-room", roomId)
            onStateChange?.invoke("Señalización: Conectado")
        }

        socket?.on("webrtc-signal") { args ->
            val data = args[0] as JSONObject
            when (data.getString("type")) {
                "offer" -> {
                    if (role == Role.RECEIVER) {
                        val sdp = SessionDescription(SessionDescription.Type.OFFER, data.getJSONObject("offer").getString("sdp"))
                        peerConnection?.setRemoteDescription(SimpleSdpObserver(), sdp)
                        createAnswer()
                    }
                }
                "answer" -> {
                    if (role == Role.TRANSMITTER) {
                        val sdp = SessionDescription(SessionDescription.Type.ANSWER, data.getJSONObject("answer").getString("sdp"))
                        peerConnection?.setRemoteDescription(SimpleSdpObserver(), sdp)
                    }
                }
                "candidate" -> {
                    val candidateObj = data.getJSONObject("candidate")
                    val candidate = IceCandidate(
                        candidateObj.getString("sdpMid"),
                        candidateObj.getInt("sdpMLineIndex"),
                        candidateObj.getString("candidate")
                    )
                    peerConnection?.addIceCandidate(candidate)
                }
            }
        }
    }

    fun startScreenCapture(mediaProjectionPermissionResultData: Intent) {
        if (role != Role.TRANSMITTER) return
        setupPeerConnection()

        videoCapturer = ScreenCapturerAndroid(mediaProjectionPermissionResultData, object : MediaProjection.Callback() {})
        
        surfaceTextureHelper = SurfaceTextureHelper.create("CaptureThread", eglBaseContext)
        videoSource = peerConnectionFactory?.createVideoSource(videoCapturer!!.isScreencast)
        videoCapturer?.initialize(surfaceTextureHelper, context, videoSource?.capturerObserver)
        
        // Configura resolución 720p a 30fps
        videoCapturer?.startCapture(1280, 720, 30)

        val videoTrack = peerConnectionFactory?.createVideoTrack("video_track", videoSource)

        if (videoTrack != null) {
            val localStream = peerConnectionFactory?.createLocalMediaStream("ARDAMS")
            localStream?.addTrack(videoTrack)
            peerConnection?.addStream(localStream)
            peerConnection?.addTrack(videoTrack)
        }

        createOffer()
    }

    fun startReceiving(surfaceViewRenderer: SurfaceViewRenderer, onConnected: (() -> Unit)? = null) {
        if (role != Role.RECEIVER) return
        this.remoteSurfaceViewRenderer = surfaceViewRenderer
        this.onStreamReceived = onConnected
        
        setupPeerConnection()
    }

    private fun setupPeerConnection() {
        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("turn:openrelay.metered.ca:80")
                .setUsername("openrelayproject")
                .setPassword("openrelayproject")
                .createIceServer(),
            PeerConnection.IceServer.builder("turn:openrelay.metered.ca:443")
                .setUsername("openrelayproject")
                .setPassword("openrelayproject")
                .createIceServer()
        )
        
        peerConnection = peerConnectionFactory?.createPeerConnection(iceServers, object : PeerConnection.Observer {
            override fun onIceCandidate(iceCandidate: IceCandidate?) {
                if (iceCandidate != null) {
                    val candidateJson = JSONObject().apply {
                        put("sdpMid", iceCandidate.sdpMid)
                        put("sdpMLineIndex", iceCandidate.sdpMLineIndex)
                        put("candidate", iceCandidate.sdp)
                    }
                    socket?.emit("webrtc-signal", JSONObject().put("type", "candidate").put("candidate", candidateJson).put("roomId", roomId))
                }
            }
            override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                when(newState) {
                    PeerConnection.IceConnectionState.NEW -> onStateChange?.invoke("Conexión: Inicializando...")
                    PeerConnection.IceConnectionState.CHECKING -> onStateChange?.invoke("Conexión: Comprobando...")
                    PeerConnection.IceConnectionState.CONNECTED -> onStateChange?.invoke("Conexión: ¡Vinculado!")
                    PeerConnection.IceConnectionState.COMPLETED -> onStateChange?.invoke("Conexión: Completado")
                    PeerConnection.IceConnectionState.FAILED -> onStateChange?.invoke("Conexión: Falló")
                    PeerConnection.IceConnectionState.DISCONNECTED -> onStateChange?.invoke("Conexión: Desconectado")
                    PeerConnection.IceConnectionState.CLOSED -> onStateChange?.invoke("Conexión: Cerrada")
                    else -> {}
                }
            }
            override fun onIceConnectionReceivingChange(p0: Boolean) {}
            override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {
                if (role == Role.RECEIVER && stream != null && stream.videoTracks.isNotEmpty()) {
                    val videoTrack = stream.videoTracks[0]
                    remoteSurfaceViewRenderer?.let {
                        videoTrack.addSink(it)
                    }
                    onStreamReceived?.invoke()
                }
            }
            override fun onRemoveStream(p0: MediaStream?) {}
            override fun onDataChannel(p0: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                if (role == Role.RECEIVER && receiver?.track() is VideoTrack) {
                    val videoTrack = receiver.track() as VideoTrack
                    remoteSurfaceViewRenderer?.let {
                        videoTrack.addSink(it)
                    }
                    onStreamReceived?.invoke()
                }
            }
            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {}
            override fun onStandardizedIceConnectionChange(newState: PeerConnection.IceConnectionState?) {}
            override fun onSelectedCandidatePairChanged(event: CandidatePairChangeEvent?) {}
            override fun onTrack(transceiver: RtpTransceiver?) {}
        })
    }

    private fun createOffer() {
        val constraints = MediaConstraints()
        peerConnection?.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(sessionDescription: SessionDescription) {
                peerConnection?.setLocalDescription(SimpleSdpObserver(), sessionDescription)
                
                val offerJson = JSONObject().apply {
                    put("type", sessionDescription.type.canonicalForm())
                    put("sdp", sessionDescription.description)
                }
                socket?.emit("webrtc-signal", JSONObject().put("type", "offer").put("offer", offerJson).put("roomId", roomId))
            }
        }, constraints)
    }

    private fun createAnswer() {
        val constraints = MediaConstraints()
        peerConnection?.createAnswer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(sessionDescription: SessionDescription) {
                peerConnection?.setLocalDescription(SimpleSdpObserver(), sessionDescription)
                
                val answerJson = JSONObject().apply {
                    put("type", sessionDescription.type.canonicalForm())
                    put("sdp", sessionDescription.description)
                }
                socket?.emit("webrtc-signal", JSONObject().put("type", "answer").put("answer", answerJson).put("roomId", roomId))
            }
        }, constraints)
    }

    fun stopCapture() {
        try {
            videoCapturer?.stopCapture()
            videoCapturer?.dispose()
            surfaceTextureHelper?.dispose()
            peerConnection?.close()
            socket?.disconnect()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(sessionDescription: SessionDescription) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(s: String) {}
        override fun onSetFailure(s: String) {}
    }
}
