import Foundation
import CoreAudio

private let TARGET_RATE: Double = 48000.0
private let OUT_CHUNK_SAMPLES = 512

public typealias GlyphixPcmCallback = @convention(c) (UnsafePointer<UInt8>, Int32) -> Void
public typealias GlyphixLogCallback = @convention(c) (UnsafePointer<CChar>) -> Void

private func emitLog(_ cb: GlyphixLogCallback?, _ msg: String) {
    guard let cb = cb else { return }
    msg.withCString { ptr in cb(ptr) }
}

private func getStringProperty(_ objectID: AudioObjectID, selector: AudioObjectPropertySelector, scope: AudioObjectPropertyScope = kAudioObjectPropertyScopeGlobal) -> String? {
    var addr = AudioObjectPropertyAddress(mSelector: selector, mScope: scope, mElement: kAudioObjectPropertyElementMain)
    var value: Unmanaged<CFString>?
    var size = UInt32(MemoryLayout<Unmanaged<CFString>?>.size)
    let status = AudioObjectGetPropertyData(objectID, &addr, 0, nil, &size, &value)
    guard status == noErr, let cf = value?.takeRetainedValue() else { return nil }
    return cf as String
}

private func getInputChannelCount(_ deviceID: AudioObjectID) -> Int {
    var addr = AudioObjectPropertyAddress(
        mSelector: kAudioDevicePropertyStreamConfiguration,
        mScope: kAudioDevicePropertyScopeInput,
        mElement: kAudioObjectPropertyElementMain
    )
    var size: UInt32 = 0
    guard AudioObjectGetPropertyDataSize(deviceID, &addr, 0, nil, &size) == noErr, size > 0 else { return 0 }
    let raw = UnsafeMutableRawPointer.allocate(byteCount: Int(size), alignment: MemoryLayout<AudioBufferList>.alignment)
    defer { raw.deallocate() }
    guard AudioObjectGetPropertyData(deviceID, &addr, 0, nil, &size, raw) == noErr else { return 0 }
    let list = UnsafeMutableAudioBufferListPointer(raw.assumingMemoryBound(to: AudioBufferList.self))
    return list.reduce(0) { $0 + Int($1.mNumberChannels) }
}

private func getDeviceSampleRate(_ deviceID: AudioObjectID) -> Double {
    var addr = AudioObjectPropertyAddress(
        mSelector: kAudioDevicePropertyNominalSampleRate,
        mScope: kAudioObjectPropertyScopeGlobal,
        mElement: kAudioObjectPropertyElementMain
    )
    var rate: Float64 = 48000.0
    var size = UInt32(MemoryLayout<Float64>.size)
    if AudioObjectGetPropertyData(deviceID, &addr, 0, nil, &size, &rate) == noErr, rate > 0 {
        return rate
    }
    return 48000.0
}

private func getAllAudioDevices() -> [AudioObjectID] {
    var addr = AudioObjectPropertyAddress(
        mSelector: kAudioHardwarePropertyDevices,
        mScope: kAudioObjectPropertyScopeGlobal,
        mElement: kAudioObjectPropertyElementMain
    )
    var size: UInt32 = 0
    guard AudioObjectGetPropertyDataSize(AudioObjectID(kAudioObjectSystemObject), &addr, 0, nil, &size) == noErr, size > 0 else { return [] }
    let count = Int(size) / MemoryLayout<AudioObjectID>.size
    var ids = [AudioObjectID](repeating: 0, count: count)
    guard AudioObjectGetPropertyData(AudioObjectID(kAudioObjectSystemObject), &addr, 0, nil, &size, &ids) == noErr else { return [] }
    return ids
}

private func getDefaultOutputDeviceUID() -> String? {
    var addr = AudioObjectPropertyAddress(
        mSelector: kAudioHardwarePropertyDefaultSystemOutputDevice,
        mScope: kAudioObjectPropertyScopeGlobal,
        mElement: kAudioObjectPropertyElementMain
    )
    var devID = AudioObjectID(kAudioObjectUnknown)
    var size = UInt32(MemoryLayout<AudioObjectID>.size)
    if AudioObjectGetPropertyData(AudioObjectID(kAudioObjectSystemObject), &addr, 0, nil, &size, &devID) != noErr || devID == kAudioObjectUnknown {
        addr.mSelector = kAudioHardwarePropertyDefaultOutputDevice
        guard AudioObjectGetPropertyData(AudioObjectID(kAudioObjectSystemObject), &addr, 0, nil, &size, &devID) == noErr else { return nil }
    }
    return getStringProperty(devID, selector: kAudioDevicePropertyDeviceUID)
}

private func getDefaultInputDeviceID() -> AudioObjectID {
    var addr = AudioObjectPropertyAddress(
        mSelector: kAudioHardwarePropertyDefaultInputDevice,
        mScope: kAudioObjectPropertyScopeGlobal,
        mElement: kAudioObjectPropertyElementMain
    )
    var devID = AudioObjectID(kAudioObjectUnknown)
    var size = UInt32(MemoryLayout<AudioObjectID>.size)
    _ = AudioObjectGetPropertyData(AudioObjectID(kAudioObjectSystemObject), &addr, 0, nil, &size, &devID)
    return devID
}

private func extractMonoFloat(from inputData: UnsafePointer<AudioBufferList>) -> [Float] {
    let abl = UnsafeMutableAudioBufferListPointer(UnsafeMutablePointer(mutating: inputData))
    guard !abl.isEmpty else { return [] }

    if abl.count > 1 {
        let first = abl[0]
        guard first.mData != nil, first.mDataByteSize > 0 else { return [] }
        let frameCount = Int(first.mDataByteSize) / MemoryLayout<Float32>.size
        var mono = [Float](repeating: 0, count: frameCount)
        var validBuffers = 0
        for buf in abl {
            guard let ptr = buf.mData?.assumingMemoryBound(to: Float32.self) else { continue }
            let count = min(frameCount, Int(buf.mDataByteSize) / MemoryLayout<Float32>.size)
            for i in 0..<count { mono[i] += ptr[i] }
            validBuffers += 1
        }
        if validBuffers > 1 {
            let inv = 1.0 / Float(validBuffers)
            for i in 0..<frameCount { mono[i] *= inv }
        }
        return mono
    }

    let buf = abl[0]
    guard let raw = buf.mData, buf.mDataByteSize > 0 else { return [] }
    let channels = max(1, Int(buf.mNumberChannels))
    let totalFloats = Int(buf.mDataByteSize) / MemoryLayout<Float32>.size
    let frames = totalFloats / channels
    let ptr = raw.assumingMemoryBound(to: Float32.self)
    if channels == 1 {
        return Array(UnsafeBufferPointer(start: ptr, count: frames))
    }
    var mono = [Float](repeating: 0, count: frames)
    let inv = 1.0 / Float(channels)
    for f in 0..<frames {
        var sum: Float = 0
        let base = f * channels
        for c in 0..<channels { sum += ptr[base + c] }
        mono[f] = sum * inv
    }
    return mono
}

private func coreAudioIOProc(
    _ inDevice: AudioObjectID,
    _ inNow: UnsafePointer<AudioTimeStamp>,
    _ inInputData: UnsafePointer<AudioBufferList>,
    _ inInputTime: UnsafePointer<AudioTimeStamp>,
    _ outOutputData: UnsafeMutablePointer<AudioBufferList>,
    _ inOutputTime: UnsafePointer<AudioTimeStamp>,
    _ inClientData: UnsafeMutableRawPointer?
) -> OSStatus {
    guard let clientData = inClientData else { return noErr }
    let session = Unmanaged<CaptureSession>.fromOpaque(clientData).takeUnretainedValue()
    let mono = extractMonoFloat(from: inInputData)
    if !mono.isEmpty {
        session.pushSamples(mono)
    }
    return noErr
}

private final class CaptureSession {
    private let lock = NSLock()
    private var deviceID = AudioObjectID(kAudioObjectUnknown)
    private var ioProcID: AudioDeviceIOProcID?
    private var aggDeviceID = AudioObjectID(kAudioObjectUnknown)
    private var tapID = AudioObjectID(kAudioObjectUnknown)
    private var retainedTapDesc: AnyObject?
    private var pcmCallback: GlyphixPcmCallback?
    private var sampleRate: Double = 48000.0
    private var accum = [Int16]()
    private var resamplePos: Double = 0.0
    private var lastSample: Float = 0.0
    private var active = false

    func stop() {
        lock.lock()
        let wasActive = active
        active = false
        let dev = deviceID
        let proc = ioProcID
        let agg = aggDeviceID
        let tap = tapID
        deviceID = AudioObjectID(kAudioObjectUnknown)
        ioProcID = nil
        aggDeviceID = AudioObjectID(kAudioObjectUnknown)
        tapID = AudioObjectID(kAudioObjectUnknown)
        retainedTapDesc = nil
        pcmCallback = nil
        accum.removeAll(keepingCapacity: false)
        resamplePos = 0.0
        lastSample = 0.0
        lock.unlock()

        guard wasActive || proc != nil || agg != kAudioObjectUnknown || tap != kAudioObjectUnknown else { return }
        if dev != kAudioObjectUnknown, let p = proc {
            AudioDeviceStop(dev, p)
            AudioDeviceDestroyIOProcID(dev, p)
        }
        if agg != kAudioObjectUnknown {
            AudioHardwareDestroyAggregateDevice(agg)
        }
        if #available(macOS 14.2, *), tap != kAudioObjectUnknown {
            AudioHardwareDestroyProcessTap(tap)
        }
    }

    func start(spec: String, pcmCb: GlyphixPcmCallback, logCb: GlyphixLogCallback?) -> Int32 {
        stop()

        var targetDev = AudioObjectID(kAudioObjectUnknown)
        var createdAgg = AudioObjectID(kAudioObjectUnknown)
        var createdTap = AudioObjectID(kAudioObjectUnknown)
        var sampleRate: Double = 48000.0

        if spec == "system" || spec.isEmpty {
            guard #available(macOS 14.2, *) else {
                emitLog(logCb, "Native CoreAudio System Audio Tap requires macOS 14.2+.")
                return -10
            }
            let tapDesc = CATapDescription(monoGlobalTapButExcludeProcesses: [])
            tapDesc.name = "Glyphix System Audio Tap"
            tapDesc.muteBehavior = .unmuted
            tapDesc.isPrivate = true

            let tapStatus = AudioHardwareCreateProcessTap(tapDesc, &createdTap)
            guard tapStatus == noErr, createdTap != kAudioObjectUnknown else {
                emitLog(logCb, "AudioHardwareCreateProcessTap failed (OSStatus \(tapStatus)). Enable Glyphix Desktop Companion under System Settings -> Privacy & Security -> Screen & System Audio Recording -> System Audio Recording Only.")
                return Int32(tapStatus)
            }

            var aggDict: [String: Any] = [
                kAudioAggregateDeviceNameKey: "Glyphix System Tap Aggregate",
                kAudioAggregateDeviceUIDKey: "com.glyphix.tap.\(UUID().uuidString)",
                kAudioAggregateDeviceIsPrivateKey: true,
                kAudioAggregateDeviceIsStackedKey: false,
                kAudioAggregateDeviceTapAutoStartKey: true,
                kAudioAggregateDeviceTapListKey: [
                    [
                        kAudioSubTapDriftCompensationKey: true,
                        kAudioSubTapUIDKey: tapDesc.uuid.uuidString
                    ]
                ]
            ]
            if let outUID = getDefaultOutputDeviceUID() {
                aggDict[kAudioAggregateDeviceMainSubDeviceKey] = outUID
                aggDict[kAudioAggregateDeviceClockDeviceKey] = outUID
                aggDict[kAudioAggregateDeviceSubDeviceListKey] = [
                    [kAudioSubDeviceUIDKey: outUID]
                ]
            }
            let aggStatus = AudioHardwareCreateAggregateDevice(aggDict as CFDictionary, &createdAgg)
            guard aggStatus == noErr, createdAgg != kAudioObjectUnknown else {
                emitLog(logCb, "AudioHardwareCreateAggregateDevice failed (OSStatus \(aggStatus)).")
                AudioHardwareDestroyProcessTap(createdTap)
                return Int32(aggStatus)
            }

            lock.lock()
            self.retainedTapDesc = tapDesc
            lock.unlock()

            var fmt = AudioStreamBasicDescription()
            var fmtSize = UInt32(MemoryLayout<AudioStreamBasicDescription>.size)
            var fmtAddr = AudioObjectPropertyAddress(
                mSelector: kAudioTapPropertyFormat,
                mScope: kAudioObjectPropertyScopeGlobal,
                mElement: kAudioObjectPropertyElementMain
            )
            if AudioObjectGetPropertyData(createdTap, &fmtAddr, 0, nil, &fmtSize, &fmt) == noErr, fmt.mSampleRate > 0 {
                sampleRate = fmt.mSampleRate
            } else {
                sampleRate = getDeviceSampleRate(createdAgg)
            }
            targetDev = createdAgg
            emitLog(logCb, "In-process CoreAudio System Audio Tap opened (\(Int(sampleRate)) Hz mono).")
        } else {
            let uid = spec.hasPrefix("dev:") ? String(spec.dropFirst(4)) : spec
            if uid == "default" {
                targetDev = getDefaultInputDeviceID()
            } else {
                for id in getAllAudioDevices() {
                    if getStringProperty(id, selector: kAudioDevicePropertyDeviceUID) == uid {
                        targetDev = id
                        break
                    }
                }
            }
            guard targetDev != kAudioObjectUnknown else {
                emitLog(logCb, "CoreAudio input device '\(uid)' not found.")
                return -20
            }
            sampleRate = getDeviceSampleRate(targetDev)
            emitLog(logCb, "In-process CoreAudio input opened on '\(uid)' (\(Int(sampleRate)) Hz).")
        }

        lock.lock()
        self.deviceID = targetDev
        self.aggDeviceID = createdAgg
        self.tapID = createdTap
        self.pcmCallback = pcmCb
        self.sampleRate = sampleRate
        self.accum.removeAll(keepingCapacity: true)
        self.accum.reserveCapacity(OUT_CHUNK_SAMPLES * 4)
        self.resamplePos = 0.0
        self.lastSample = 0.0
        self.active = true
        lock.unlock()

        var procID: AudioDeviceIOProcID?
        let selfPtr = Unmanaged.passUnretained(self).toOpaque()
        let createStatus = AudioDeviceCreateIOProcID(targetDev, coreAudioIOProc, selfPtr, &procID)
        guard createStatus == noErr, let validProc = procID else {
            emitLog(logCb, "AudioDeviceCreateIOProcID failed (OSStatus \(createStatus)).")
            stop()
            return Int32(createStatus)
        }

        lock.lock()
        self.ioProcID = validProc
        lock.unlock()

        let startStatus = AudioDeviceStart(targetDev, validProc)
        guard startStatus == noErr else {
            emitLog(logCb, "AudioDeviceStart failed (OSStatus \(startStatus)).")
            stop()
            return Int32(startStatus)
        }
        return 0
    }

    fileprivate func pushSamples(_ samples: [Float]) {
        lock.lock()
        guard active, let cb = pcmCallback else {
            lock.unlock()
            return
        }
        let sampleRate = self.sampleRate

        if abs(sampleRate - TARGET_RATE) < 1.0 {
            for s in samples {
                let c = max(-1.0, min(1.0, s))
                accum.append(Int16(c * 32767.0))
            }
        } else {
            let step = sampleRate / TARGET_RATE
            let n = samples.count
            while resamplePos < Double(n) {
                let idx = Int(resamplePos)
                let frac = Float(resamplePos - Double(idx))
                let s0 = idx == 0 ? lastSample : samples[idx - 1]
                let s1 = samples[min(idx, n - 1)]
                let val = max(-1.0, min(1.0, s0 + (s1 - s0) * frac))
                accum.append(Int16(val * 32767.0))
                resamplePos += step
            }
            resamplePos -= Double(n)
            lastSample = samples[n - 1]
        }

        var chunksToSend: [[Int16]] = []
        while accum.count >= OUT_CHUNK_SAMPLES {
            chunksToSend.append(Array(accum.prefix(OUT_CHUNK_SAMPLES)))
            accum.removeFirst(OUT_CHUNK_SAMPLES)
        }
        lock.unlock()

        for chunk in chunksToSend {
            chunk.withUnsafeBytes { raw in
                if let ptr = raw.bindMemory(to: UInt8.self).baseAddress {
                    cb(ptr, Int32(raw.count))
                }
            }
        }
    }
}

private let gSession = CaptureSession()

@_cdecl("glyphix_audio_list_devices")
public func glyphix_audio_list_devices(_ outBuf: UnsafeMutablePointer<CChar>, _ bufLen: Int32) -> Int32 {
    guard bufLen > 1 else { return 0 }
    var lines: [String] = []
    if #available(macOS 14.2, *) {
        lines.append("system|Mac System Audio (Direct CoreAudio Tap)|1")
    }
    for id in getAllAudioDevices() {
        guard getInputChannelCount(id) > 0 else { continue }
        guard let uid = getStringProperty(id, selector: kAudioDevicePropertyDeviceUID),
              let name = getStringProperty(id, selector: kAudioDevicePropertyDeviceNameCFString) else { continue }
        if uid.hasPrefix("com.glyphix.tap.") { continue }
        let lower = name.lowercased()
        let isLoopback = lower.contains("blackhole") || lower.contains("loopback") || lower.contains("soundflower") || lower.contains("vb-cable")
        let safeName = name.replacingOccurrences(of: "|", with: " ")
        lines.append("dev:\(uid)|\(safeName)|\(isLoopback ? 1 : 0)")
    }
    let joined = lines.joined(separator: "\n")
    let utf8 = Array(joined.utf8)
    let copyLen = min(utf8.count, Int(bufLen) - 1)
    for i in 0..<copyLen {
        outBuf[i] = CChar(bitPattern: utf8[i])
    }
    outBuf[copyLen] = 0
    return Int32(copyLen)
}

@_cdecl("glyphix_audio_start")
public func glyphix_audio_start(
    _ deviceSpec: UnsafePointer<CChar>?,
    _ pcmCb: GlyphixPcmCallback?,
    _ logCb: GlyphixLogCallback?
) -> Int32 {
    guard let cb = pcmCb else { return -1 }
    let spec = deviceSpec != nullPointer ? String(cString: deviceSpec!) : "system"
    return gSession.start(spec: spec, pcmCb: cb, logCb: logCb)
}

private let nullPointer: UnsafePointer<CChar>? = nil

@_cdecl("glyphix_audio_stop")
public func glyphix_audio_stop() {
    gSession.stop()
}
