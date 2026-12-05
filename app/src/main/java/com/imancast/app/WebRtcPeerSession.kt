
package com.imancast.app

import org.json.JSONObject
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoTrack

class WebRtcPeerSession(
    private val factory: PeerConnectionFactory,
    private val onStatus: (String) -> Unit,
    private val onRemoteVideo: (VideoTrack) -> Unit
) {

    private var peerConnection: PeerConnection? = null
    private var signaling: LanSignaling? = null
    private var senderMode = false

    private val pendingIceCandidates =
        mutableListOf<IceCandidate>()

    @Volatile
    private var remoteDescriptionReady = false

    @Volatile
    private var stopped = false

    @Synchronized
    fun startSender(
        videoTrack: VideoTrack,
        port: Int = LanSignaling.DEFAULT_PORT
    ) {
        if (peerConnection != null) {
            onStatus("اتصال قبلی هنوز فعال است")
            return
        }

        stopped = false
        senderMode = true
        remoteDescriptionReady = false

        synchronized(pendingIceCandidates) {
            pendingIceCandidates.clear()
        }

        if (!createPeerConnection()) return

        try {
            peerConnection?.addTrack(
                videoTrack,
                listOf("IMAN_CAST_STREAM")
            ) ?: throw IllegalStateException(
                "PeerConnection در دسترس نیست"
            )
        } catch (error: Exception) {
            onStatus(
                "افزودن تصویر به WebRTC ناموفق بود: ${error.message}"
            )
            stop()
            return
        }

        signaling = createSignaling()

        onStatus("در حال راه‌اندازی سرور ارتباط محلی...")
        signaling?.startServer(port)
    }

    @Synchronized
    fun connectAsReceiver(
        host: String,
        port: Int = LanSignaling.DEFAULT_PORT
    ) {
        if (peerConnection != null) {
            onStatus("اتصال قبلی هنوز فعال است")
            return
        }

        stopped = false
        senderMode = false
        remoteDescriptionReady = false

        synchronized(pendingIceCandidates) {
            pendingIceCandidates.clear()
        }

        if (!createPeerConnection()) return

        signaling = createSignaling()

        onStatus("در حال اتصال به گوشی فرستنده...")
        signaling?.connect(host.trim(), port)
    }

    private fun createSignaling(): LanSignaling {
        return LanSignaling(
            onConnected = {
                if (stopped) return@LanSignaling

                onStatus("ارتباط شبکه برقرار شد")

                if (senderMode) {
                    createOffer()
                }
            },
            onMessage = { message ->
                if (!stopped) {
                    handleSignalingMessage(message)
                }
            },
            onDisconnected = {
                if (!stopped) {
                    onStatus("ارتباط شبکه قطع شد")
                }
            },
            onError = { error ->
                if (!stopped) {
                    onStatus(error)
                }
            },
            onListening = {
                if (!stopped && senderMode) {
                    onStatus(
                        "سرور واقعاً آماده است؛ منتظر اتصال گوشی گیرنده..."
                    )
                }
            }
        )
    }

    private fun createPeerConnection(): Boolean {
        return try {
            val configuration =
                PeerConnection.RTCConfiguration(emptyList())

            val observer = object : PeerConnection.Observer {

                override fun onSignalingChange(
                    state: PeerConnection.SignalingState
                ) {
                    if (!stopped) {
                        onStatus("وضعیت سیگنالینگ: $state")
                    }
                }

                override fun onIceConnectionChange(
                    state: PeerConnection.IceConnectionState
                ) {
                    if (stopped) return

                    when (state) {
                        PeerConnection.IceConnectionState.CONNECTED,
                        PeerConnection.IceConnectionState.COMPLETED -> {
                            onStatus("اتصال رسانه برقرار شد")
                        }

                        PeerConnection.IceConnectionState.CHECKING -> {
                            onStatus("در حال برقراری مسیر تصویر...")
                        }

                        PeerConnection.IceConnectionState.FAILED -> {
                            onStatus(
                                "اتصال رسانه ناموفق بود؛ شبکه دو گوشی را بررسی کن"
                            )
                        }

                        PeerConnection.IceConnectionState.DISCONNECTED -> {
                            onStatus("ارتباط رسانه قطع شده است")
                        }

                        PeerConnection.IceConnectionState.CLOSED -> {
                            onStatus("ارتباط رسانه بسته شد")
                        }

                        else -> {
                            onStatus("وضعیت اتصال رسانه: $state")
                        }
                    }
                }

                override fun onIceConnectionReceivingChange(
                    receiving: Boolean
                ) {
                }

                override fun onIceGatheringChange(
                    state: PeerConnection.IceGatheringState
                ) {
                }

                override fun onIceCandidate(
                    candidate: IceCandidate
                ) {
                    if (stopped) return

                    val message = JSONObject()
                        .put("type", "ice")
                        .put("sdpMid", candidate.sdpMid)
                        .put("sdpMLineIndex", candidate.sdpMLineIndex)
                        .put("candidate", candidate.sdp)

                    if (signaling?.sendMessage(message) != true) {
                        onStatus("ارسال مسیر شبکه ناموفق بود")
                    }
                }

                override fun onIceCandidatesRemoved(
                    candidates: Array<IceCandidate>
                ) {
                }

                override fun onAddStream(stream: MediaStream) {
                    if (stopped) return

                    stream.videoTracks.firstOrNull()?.let {
                        onRemoteVideo(it)
                    }
                }

                override fun onRemoveStream(stream: MediaStream) {
                }

                override fun onDataChannel(
                    dataChannel: org.webrtc.DataChannel
                ) {
                }

                override fun onRenegotiationNeeded() {
                }

                override fun onAddTrack(
                    receiver: RtpReceiver,
                    mediaStreams: Array<MediaStream>
                ) {
                    if (stopped) return

                    val track = receiver.track()

                    if (track is VideoTrack) {
                        onRemoteVideo(track)
                    }
                }
            }

            peerConnection = factory.createPeerConnection(
                configuration,
                observer
            )

            if (peerConnection == null) {
                onStatus("ساخت PeerConnection ناموفق بود")
                false
            } else {
                true
            }

        } catch (error: Exception) {
            onStatus(
                "خطای ساخت موتور WebRTC: ${error.message}"
            )
            false
        }
    }

    private fun createOffer() {
        val connection = peerConnection ?: return

        connection.createOffer(
            object : SdpObserver {

                override fun onCreateSuccess(
                    description: SessionDescription
                ) {
                    if (stopped) return

                    connection.setLocalDescription(
                        object : SdpObserver {

                            override fun onSetSuccess() {
                                sendDescription(
                                    "offer",
                                    description.description
                                )
                            }

                            override fun onSetFailure(error: String) {
                                onStatus(
                                    "ثبت Offer ناموفق بود: $error"
                                )
                            }

                            override fun onCreateSuccess(
                                description: SessionDescription
                            ) {
                            }

                            override fun onCreateFailure(error: String) {
                            }
                        },
                        description
                    )
                }

                override fun onSetSuccess() {
                }

                override fun onCreateFailure(error: String) {
                    onStatus("ساخت Offer ناموفق بود: $error")
                }

                override fun onSetFailure(error: String) {
                }
            },
            MediaConstraints()
        )
    }

    private fun createAnswer() {
        val connection = peerConnection ?: return

        connection.createAnswer(
            object : SdpObserver {

                override fun onCreateSuccess(
                    description: SessionDescription
                ) {
                    if (stopped) return

                    connection.setLocalDescription(
                        object : SdpObserver {

                            override fun onSetSuccess() {
                                sendDescription(
                                    "answer",
                                    description.description
                                )
                            }

                            override fun onSetFailure(error: String) {
                                onStatus(
                                    "ثبت Answer ناموفق بود: $error"
                                )
                            }

                            override fun onCreateSuccess(
                                description: SessionDescription
                            ) {
                            }

                            override fun onCreateFailure(error: String) {
                            }
                        },
                        description
                    )
                }

                override fun onSetSuccess() {
                }

                override fun onCreateFailure(error: String) {
                    onStatus("ساخت Answer ناموفق بود: $error")
                }

                override fun onSetFailure(error: String) {
                }
            },
            MediaConstraints()
        )
    }

    private fun sendDescription(
        type: String,
        sdp: String
    ) {
        if (stopped) return

        val message = JSONObject()
            .put("type", type)
            .put("sdp", sdp)

        if (signaling?.sendMessage(message) == true) {
            onStatus("$type با موفقیت ارسال شد")
        } else {
            onStatus("ارسال $type ناموفق بود")
        }
    }

    private fun handleSignalingMessage(
        message: JSONObject
    ) {
        if (stopped) return

        when (message.optString("type")) {

            "offer" -> {
                if (senderMode) return

                val sdp = message.optString("sdp")
                if (sdp.isBlank()) return

                setRemoteDescription(
                    SessionDescription.Type.OFFER,
                    sdp
                ) {
                    createAnswer()
                }
            }

            "answer" -> {
                if (!senderMode) return

                val sdp = message.optString("sdp")
                if (sdp.isBlank()) return

                setRemoteDescription(
                    SessionDescription.Type.ANSWER,
                    sdp
                ) {
                    onStatus("پاسخ گوشی گیرنده دریافت شد")
                }
            }

            "ice" -> {
                val candidateText =
                    message.optString("candidate")

                if (candidateText.isBlank()) return

                val candidate = IceCandidate(
                    message.optString("sdpMid"),
                    message.optInt("sdpMLineIndex"),
                    candidateText
                )

                synchronized(pendingIceCandidates) {
                    if (remoteDescriptionReady) {
                        peerConnection?.addIceCandidate(candidate)
                    } else {
                        pendingIceCandidates.add(candidate)
                    }
                }
            }
        }
    }

    private fun setRemoteDescription(
        type: SessionDescription.Type,
        sdp: String,
        onSuccess: () -> Unit
    ) {
        val connection = peerConnection ?: return

        val description = SessionDescription(type, sdp)

        connection.setRemoteDescription(
            object : SdpObserver {

                override fun onSetSuccess() {
                    if (stopped) return

                    synchronized(pendingIceCandidates) {
                        remoteDescriptionReady = true

                        pendingIceCandidates.forEach {
                            connection.addIceCandidate(it)
                        }

                        pendingIceCandidates.clear()
                    }

                    onSuccess()
                }

                override fun onSetFailure(error: String) {
                    onStatus(
                        "ثبت توضیحات اتصال ناموفق بود: $error"
                    )
                }

                override fun onCreateSuccess(
                    description: SessionDescription
                ) {
                }

                override fun onCreateFailure(error: String) {
                }
            },
            description
        )
    }

    @Synchronized
    fun stop() {
        stopped = true

        signaling?.release()
        signaling = null

        remoteDescriptionReady = false

        synchronized(pendingIceCandidates) {
            pendingIceCandidates.clear()
        }

        try {
            peerConnection?.close()
        } catch (_: Exception) {
        }

        try {
            peerConnection?.dispose()
        } catch (_: Exception) {
        }

        peerConnection = null
        senderMode = false

        onStatus("اتصال WebRTC متوقف شد")
    }
}
