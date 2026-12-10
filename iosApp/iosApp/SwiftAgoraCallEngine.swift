import Foundation
import UIKit
import AVFoundation
import SharedUI
#if canImport(AgoraRtcKit)
import AgoraRtcKit
#endif

final class SwiftAgoraCallEngine: NSObject, IosAgoraCallEngine {
    #if canImport(AgoraRtcKit)
    private var agoraKit: AgoraRtcEngineKit?
    #endif
    private weak var listener: IosAgoraCallListener?

    func joinChannel(
        appId: String,
        token: String,
        channelName: String,
        userAccount: String,
        isVideoCall: Bool,
        speakerOn: Bool,
        localView: UIView,
        listener: IosAgoraCallListener
    ) {
        self.listener = listener
        #if canImport(AgoraRtcKit)
        leaveChannel()

        let config = AgoraRtcEngineConfig()
        config.appId = appId
        config.channelProfile = .communication

        let engine = AgoraRtcEngineKit.sharedEngine(with: config, delegate: self)
        self.agoraKit = engine

        engine.setAudioProfile(.speechStandard)
        engine.setAudioScenario(.default)
        engine.enableAudio()
        engine.enableLocalAudio(true)
        engine.muteLocalAudioStream(false)
        engine.muteAllRemoteAudioStreams(false)
        engine.setDefaultAudioRouteToSpeakerphone(speakerOn)
        engine.setParameters("{\"che.audio.fec\":true}")
        engine.setParameters("{\"che.audio.dtx\":true}")

        if isVideoCall {
            engine.enableVideo()
            let videoConfig = AgoraVideoEncoderConfiguration(
                size: CGSize(width: 480, height: 360),
                frameRate: .fps15,
                bitrate: AgoraVideoBitrateStandard,
                orientationMode: .adaptative,
                mirrorMode: .auto
            )
            videoConfig.minBitrate = 120
            videoConfig.degradationPreference = .maintainFramerate
            engine.setVideoEncoderConfiguration(videoConfig)
            engine.enableDualStreamMode(true)
            engine.setRemoteSubscribeFallbackOption(.audioOnly)

            let localCanvas = AgoraRtcVideoCanvas()
            localCanvas.uid = 0
            localCanvas.view = localView
            localCanvas.renderMode = .hidden
            engine.setupLocalVideo(localCanvas)
            engine.startPreview()
        } else {
            engine.disableVideo()
        }

        let mediaOptions = AgoraRtcChannelMediaOptions()
        mediaOptions.channelProfile = .communication
        mediaOptions.clientRoleType = .broadcaster
        mediaOptions.autoSubscribeAudio = true
        mediaOptions.autoSubscribeVideo = isVideoCall
        mediaOptions.publishMicrophoneTrack = true
        mediaOptions.publishCameraTrack = isVideoCall

        let cleanToken: String? = token.isEmpty ? nil : token
        engine.joinChannel(
            byToken: cleanToken,
            channelId: channelName,
            userAccount: userAccount,
            mediaOptions: mediaOptions
        ) { [weak self] _, uid, _ in
            self?.listener?.onJoinChannelSuccess(uid: Int32(uid))
        }
        #else
        listener.onError(code: -1)
        #endif
    }

    func attachRemoteVideo(uid: Int32, view: UIView) {
        #if canImport(AgoraRtcKit)
        DispatchQueue.main.async {
            let canvas = AgoraRtcVideoCanvas()
            canvas.uid = UInt(uid)
            canvas.view = view
            canvas.renderMode = .hidden
            self.agoraKit?.setupRemoteVideo(canvas)
        }
        #endif
    }

    func setMicMuted(muted: Bool) {
        #if canImport(AgoraRtcKit)
        agoraKit?.muteLocalAudioStream(muted)
        #endif
    }

    func setCameraOff(off: Bool) {
        #if canImport(AgoraRtcKit)
        agoraKit?.enableLocalVideo(!off)
        agoraKit?.muteLocalVideoStream(off)
        #endif
    }

    func setSpeakerOn(on: Bool) {
        #if canImport(AgoraRtcKit)
        agoraKit?.setEnableSpeakerphone(on)
        #endif
        let session = AVAudioSession.sharedInstance()
        try? session.overrideOutputAudioPort(on ? .speaker : .none)
    }

    func switchCamera() {
        #if canImport(AgoraRtcKit)
        agoraKit?.switchCamera()
        #endif
    }

    func leaveChannel() {
        #if canImport(AgoraRtcKit)
        agoraKit?.stopPreview()
        agoraKit?.leaveChannel(nil)
        AgoraRtcEngineKit.destroy()
        agoraKit = nil
        #endif
    }
}

#if canImport(AgoraRtcKit)
extension SwiftAgoraCallEngine: AgoraRtcEngineDelegate {
    func rtcEngine(_ engine: AgoraRtcEngineKit, didJoinedOfUid uid: UInt, elapsed: Int) {
        listener?.onUserJoined(uid: Int32(uid))
    }

    func rtcEngine(_ engine: AgoraRtcEngineKit, didOfflineOfUid uid: UInt, reason: AgoraUserOfflineReason) {
        listener?.onUserOffline(uid: Int32(uid), dropped: reason == .dropped)
    }

    func rtcEngine(_ engine: AgoraRtcEngineKit, didVideoMuted muted: Bool, byUid uid: UInt) {
        listener?.onUserMuteVideo(uid: Int32(uid), muted: muted)
    }

    func rtcEngine(
        _ engine: AgoraRtcEngineKit,
        connectionChangedTo state: AgoraConnectionState,
        reason: AgoraConnectionChangedReason
    ) {
        listener?.onConnectionStateChanged(
            reconnecting: state == .reconnecting,
            failed: state == .failed
        )
    }

    func rtcEngine(
        _ engine: AgoraRtcEngineKit,
        networkQuality uid: UInt,
        txQuality: AgoraNetworkQuality,
        rxQuality: AgoraNetworkQuality
    ) {
        let worst = max(txQuality.rawValue, rxQuality.rawValue)
        listener?.onNetworkQuality(uid: Int32(uid), quality: Int32(worst))
    }

    func rtcEngine(_ engine: AgoraRtcEngineKit, didOccurError errorCode: AgoraErrorCode) {
        listener?.onError(code: Int32(errorCode.rawValue))
    }
}
#endif
