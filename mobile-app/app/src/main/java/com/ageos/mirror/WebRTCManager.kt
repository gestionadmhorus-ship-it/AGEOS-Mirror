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
    private val roomId: String
) {

    private var peerConnectionFactory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var eglBaseContext: EglBase.Context = EglBase.create().eglBaseContext
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private var videoCapturer: VideoCapturer? = null
    private var socket: Socket? = null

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
        }

        socket?.on("webrtc-signal") { args ->
            val data = args[0] as JSONObject
            when (data.getString("type")) {
                "answer" -> {
                    val sdp = SessionDescription(SessionDescription.Type.ANSWER, data.getJSONObject("answer").getString("sdp"))
                    peerConnection?.setRemoteDescription(SimpleSdpObserver(), sdp)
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
        videoCapturer = ScreenCapturerAndroid(mediaProjectionPermissionResultData, object : MediaProjection.Callback() {})
        
        surfaceTextureHelper = SurfaceTextureHelper.create("CaptureThread", eglBaseContext)
        videoSource = peerConnectionFactory?.createVideoSource(videoCapturer!!.isScreencast)
        videoCapturer?.initialize(surfaceTextureHelper, context, videoSource?.capturerObserver)
        
        // Configura resolución 720p a 30fps para buena relación calidad/rendimiento
        videoCapturer?.startCapture(1280, 720, 30)

        val videoTrack = peerConnectionFactory?.createVideoTrack("video_track", videoSource)

        // Configurar IceServers (Google STUN + OpenRelay TURN)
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
            override fun onIceConnectionChange(p0: PeerConnection.IceConnectionState?) {}
            override fun onIceConnectionReceivingChange(p0: Boolean) {}
            override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
            override fun onAddStream(p0: MediaStream?) {}
            override fun onRemoveStream(p0: MediaStream?) {}
            override fun onDataChannel(p0: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(p0: RtpReceiver?, p1: Array<out MediaStream>?) {}
            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {}
            override fun onStandardizedIceConnectionChange(newState: PeerConnection.IceConnectionState?) {}
            override fun onSelectedCandidatePairChanged(event: CandidatePairChangeEvent?) {}
            override fun onTrack(transceiver: RtpTransceiver?) {}
        })

        if (videoTrack != null) {
            val localStream = peerConnectionFactory?.createLocalMediaStream("ARDAMS")
            localStream?.addTrack(videoTrack)
            peerConnection?.addStream(localStream)
            peerConnection?.addTrack(videoTrack) // Añadimos ambos para máxima compatibilidad
        }

        createOffer()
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
