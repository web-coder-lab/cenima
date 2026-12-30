package com.family.cinema

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import io.socket.client.Ack
import io.socket.emitter.Emitter
import org.json.JSONObject
import org.webrtc.*

private open class Sdp : SdpObserver {
    override fun onCreateSuccess(description: SessionDescription) {}
    override fun onSetSuccess() {}
    override fun onCreateFailure(error: String) {}
    override fun onSetFailure(error: String) {}
}

private class Peer {
    lateinit var connection: PeerConnection
    var localStream: MediaStream? = null
    var ready = false
    val waiting = mutableListOf<IceCandidate>()
}

// Each member connects directly to the other room members (up to eight). All peer operations run on the main thread.
class Voice(context: Context, private val net: Net, micAllowed: Boolean) {
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val socket = net.link
    private val peers = mutableMapOf<Int, Peer>()
    private val outboundSpeakingPeers = mutableSetOf<Int>()
    private var servers = listOf<PeerConnection.IceServer>()
    private var closed = false
    private val factory: PeerConnectionFactory
    private val source: AudioSource?
    private val mic: AudioTrack?
    private val onSignal: Emitter.Listener
    private val onGone: Emitter.Listener

    init {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context.applicationContext).createInitializationOptions())
        factory = PeerConnectionFactory.builder().createPeerConnectionFactory()
        source = if (micAllowed) factory.createAudioSource(MediaConstraints()) else null
        mic = source?.let { factory.createAudioTrack("mic", it) }
        mic?.setEnabled(false)
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        val headphones = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        }
        @Suppress("DEPRECATION")
        run { audio.isSpeakerphoneOn = !headphones }

        onSignal = Emitter.Listener { args ->
            val message = args[0] as JSONObject
            main.post { if (!closed) receive(message.getInt("from"), message.getJSONObject("data")) }
        }
        onGone = Emitter.Listener { args ->
            val id = args[0] as Int
            main.post {
                if (!closed) peers.remove(id)?.let { peer ->
                    outboundSpeakingPeers.remove(id)
                    net.localSpeaking = outboundSpeakingPeers.isNotEmpty()
                    peer.connection.dispose()
                    peer.localStream?.dispose()
                }
            }
        }
        socket?.on("voice:signal", onSignal)
        socket?.on("voice:gone", onGone)
        join()
    }

    private fun join() {
        socket?.emit("voice:join", arrayOf<Any>(), Ack { args ->
            val reply = args[0] as JSONObject
            main.post {
                if (closed) return@post
                val ice = reply.getJSONArray("ice")
                servers = (0 until ice.length()).map { i ->
                    val s = ice.getJSONObject(i)
                    PeerConnection.IceServer.builder(s.getString("urls"))
                        .setUsername(s.optString("username")).setPassword(s.optString("credential")).createIceServer()
                }
                val others = reply.getJSONArray("peers")
                for (i in 0 until others.length()) offer(others.getInt(i))
            }
        })
    }

    private fun send(to: Int, data: JSONObject) {
        socket?.emit("voice:signal", JSONObject().put("to", to).put("data", data))
    }

    private fun create(id: Int): Peer {
        peers.remove(id)?.let { old ->
            old.connection.dispose()
            old.localStream?.dispose()
        }
        val peer = Peer()
        val config = PeerConnection.RTCConfiguration(servers)
        config.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        peer.connection = factory.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onIceCandidate(c: IceCandidate) {
                main.post {
                    if (!closed) send(
                    id,
                    JSONObject().put(
                        "candidate",
                        JSONObject()
                            .put("candidate", c.sdp)
                            .put("sdpMid", c.sdpMid ?: "0")
                            .put("sdpMLineIndex", c.sdpMLineIndex)
                    )
                )
                }
            }
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
            override fun onSignalingChange(state: PeerConnection.SignalingState) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {}
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}
            override fun onAddStream(stream: MediaStream) {}
            override fun onRemoveStream(stream: MediaStream) {}
            override fun onDataChannel(channel: DataChannel) {}
            override fun onRenegotiationNeeded() {}
        })!!
        peers[id] = peer
        return peer
    }

    private fun describe(id: Int, peer: Peer, isOffer: Boolean) {
        val observer = object : Sdp() {
            override fun onCreateSuccess(description: SessionDescription) {
                main.post {
                    if (closed || peers[id] !== peer) return@post
                    peer.connection.setLocalDescription(Sdp(), description)
                    send(
                        id,
                        JSONObject().put(
                            "description",
                            JSONObject()
                                .put("type", description.type.canonicalForm())
                                .put("sdp", description.description)
                        )
                    )
                }
            }
        }
        val constraints = MediaConstraints()
        constraints.mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
        if (isOffer) peer.connection.createOffer(observer, constraints) else peer.connection.createAnswer(observer, constraints)
    }

    private fun attachMic(id: Int, peer: Peer) {
        val track = mic ?: return
        val stream = factory.createLocalMediaStream("cenima-$id")
        stream.addTrack(track)
        peer.localStream = stream
        // Give the browser a MediaStream id so its ontrack handler receives event.streams[0].
        peer.connection.addTrack(track, listOf(stream.id))
    }

    private fun offer(id: Int) {
        val peer = create(id)
        attachMic(id, peer)
        describe(id, peer, true)
    }

    private fun receive(from: Int, data: JSONObject) {
        if (data.has("candidate")) {
            // Accept standard browser ICE objects and the earlier flat Android format.
            val candidateData = data.optJSONObject("candidate") ?: data
            val sdpMid = candidateData.optString("sdpMid", candidateData.optString("mid", "0"))
            val line = candidateData.optInt("sdpMLineIndex", candidateData.optInt("line", 0))
            val candidateText = candidateData.optString("candidate")
            if (candidateText.isBlank()) return
            val candidate = IceCandidate(sdpMid, line, candidateText)
            val peer = peers[from] ?: return
            if (peer.ready) peer.connection.addIceCandidate(candidate) else peer.waiting.add(candidate)
            return
        }

        // The website sends { description: { type, sdp } }; accept the legacy flat form too.
        val descriptionData = data.optJSONObject("description") ?: data
        val descriptionType = descriptionData.optString("type")
        val isOffer = descriptionType == "offer"
        val type = when (descriptionType) {
            "offer" -> SessionDescription.Type.OFFER
            "answer" -> SessionDescription.Type.ANSWER
            else -> return
        }
        val sdp = descriptionData.optString("sdp")
        if (sdp.isBlank()) return
        val peer = if (isOffer) create(from) else peers[from] ?: return
        peer.connection.setRemoteDescription(object : Sdp() {
            override fun onSetSuccess() {
                main.post {
                    if (closed || peers[from] !== peer) return@post
                    peer.ready = true
                    peer.waiting.forEach { peer.connection.addIceCandidate(it) }
                    peer.waiting.clear()
                    if (isOffer) {
                        attachMic(from, peer)
                        describe(from, peer, false)
                    }
                }
            }
        }, SessionDescription(type, sdp))
    }

    fun setMic(on: Boolean) {
        if (!closed) mic?.setEnabled(on)
    }

    fun apply(all: Float) {
        if (closed) return
        peers.forEach { (id, peer) ->
            peer.connection.receivers.forEach { (it.track() as? AudioTrack)?.setVolume((all * (net.volumes[id] ?: 1f)).toDouble()) }
        }
    }

    fun poll() {
        if (closed) return
        net.speaking = net.speaking.filter { it in peers }.toSet()
        outboundSpeakingPeers.retainAll(peers.keys)
        net.localSpeaking = outboundSpeakingPeers.isNotEmpty()
        peers.forEach { (id, peer) ->
            peer.connection.getStats { report ->
                val inboundLoud = report.statsMap.values.any {
                    it.type == "inbound-rtp" && ((it.members["audioLevel"] as? Number)?.toDouble() ?: 0.0) > 0.03
                }
                val outboundLoud = net.micOn && report.statsMap.values.any {
                    (it.type == "media-source" || it.type == "outbound-rtp") &&
                        it.members["kind"]?.toString() == "audio" &&
                        ((it.members["audioLevel"] as? Number)?.toDouble() ?: 0.0) > 0.035
                }
                main.post {
                    if (closed) return@post
                    net.speaking = if (inboundLoud) net.speaking + id else net.speaking - id
                    if (outboundLoud) outboundSpeakingPeers.add(id) else outboundSpeakingPeers.remove(id)
                    net.localSpeaking = outboundSpeakingPeers.isNotEmpty()
                }
            }
        }
    }

    fun close() {
        closed = true
        socket?.emit("voice:leave")
        socket?.off("voice:signal", onSignal)
        socket?.off("voice:gone", onGone)
        peers.values.forEach {
            it.connection.dispose()
            it.localStream?.dispose()
        }
        peers.clear()
        outboundSpeakingPeers.clear()
        mic?.dispose()
        source?.dispose()
        factory.dispose()
        audio.mode = AudioManager.MODE_NORMAL
        net.speaking = emptySet()
        net.localSpeaking = false
    }
}
