import Foundation
import CoreAudio

let TARGET_RATE: Double = 48000.0
let OUT_CHUNK_SAMPLES = 512

func getStringProperty(_ objectID: AudioObjectID, selector: AudioObjectPropertySelector, scope: AudioObjectPropertyScope = kAudioObjectPropertyScopeGlobal) -> String? {
    var addr = AudioObjectPropertyAddress(mSelector: selector, mScope: scope, mElement: kAudioObjectPropertyElementMain)
    var value: Unmanaged<CFString>?
    var size = UInt32(MemoryLayout<Unmanaged<CFString>?>.size)
    let status = AudioObjectGetPropertyData(objectID, &addr, 0, nil, &size, &value)
    guard status == noErr, let cf = value?.takeRetainedValue() else { return nil }
    return cf as String
}

func getInputChannelCount(_ deviceID: AudioObjectID) -> Int {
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

func getDeviceSampleRate(_ deviceID: AudioObjectID) -> Double {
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

func getAllAudioDevices() -> [AudioObjectID] {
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

func getDefaultOutputDeviceUID() -> String? {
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

func getDefaultInputDeviceID() -> AudioObjectID {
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

func listDevices() {
    if #available(macOS 14.2, *) {
        print("system|Mac System Audio (Direct CoreAudio Tap)|1")
    }
    for id in getAllAudioDevices() {
        let ch = getInputChannelCount(id)
        guard ch > 0 else { continue }
        guard let uid = getStringProperty(id, selector: kAudioDevicePropertyDeviceUID),
              let name = getStringProperty(id, selector: kAudioDevicePropertyDeviceNameCFString) else { continue }
        if uid.hasPrefix("com.glyphix.tap.") { continue }
        let lower = name.lowercased()
        let isLoopback = lower.contains("blackhole") || lower.contains("loopback") || lower.contains("soundflower") || lower.contains("vb-cable")
        let safeName = name.replacingOccurrences(of: "|", with: " ")
        print("dev:\(uid)|\(safeName)|\(isLoopback ? 1 : 0)")
    }
    fflush(stdout)
}

final class PcmWriter {
    private var accum = [Int16]()
    private var resamplePos: Double = 0.0
    private var lastSample: Float = 0.0

    init() {
        accum.reserveCapacity(OUT_CHUNK_SAMPLES * 4)
    }

    func pushMonoFloat(_ samples: [Float], sampleRate: Double) {
        guard !samples.isEmpty else { return }
        if abs(sampleRate - TARGET_RATE) < 1.0 {
            for s in samples {
                let clamped = max(-1.0, min(1.0, s))
                accum.append(Int16(clamped * 32767.0))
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

        while accum.count >= OUT_CHUNK_SAMPLES {
            let slice = Array(accum.prefix(OUT_CHUNK_SAMPLES))
            accum.removeFirst(OUT_CHUNK_SAMPLES)
            let bytesWritten = slice.withUnsafeBytes { raw -> Int in
                guard let base = raw.baseAddress else { return -1 }
                return fwrite(base, 1, raw.count, stdout)
            }
            fflush(stdout)
            if bytesWritten < OUT_CHUNK_SAMPLES * 2 {
                exit(0)
            }
        }
    }
}

func extractMonoFloat(from inputData: UnsafePointer<AudioBufferList>) -> [Float] {
    let abl = UnsafeMutableAudioBufferListPointer(UnsafeMutablePointer(mutating: inputData))
    guard !abl.isEmpty else { return [] }

    // Non-interleaved (multiple buffers, 1 channel each)
    if abl.count > 1 {
        let first = abl[0]
        guard first.mData != nil, first.mDataByteSize > 0 else { return [] }
        let frameCount = Int(first.mDataByteSize) / MemoryLayout<Float32>.size
        var mono = [Float](repeating: 0, count: frameCount)
        var validBuffers = 0
        for buf in abl {
            guard let ptr = buf.mData?.assumingMemoryBound(to: Float32.self) else { continue }
            let count = min(frameCount, Int(buf.mDataByteSize) / MemoryLayout<Float32>.size)
            for i in 0..<count {
                mono[i] += ptr[i]
            }
            validBuffers += 1
        }
        if validBuffers > 1 {
            let inv = 1.0 / Float(validBuffers)
            for i in 0..<frameCount { mono[i] *= inv }
        }
        return mono
    }

    // Single buffer (mono or interleaved stereo/multi-channel)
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

func runCaptureOnDevice(_ deviceID: AudioObjectID, explicitSampleRate: Double? = nil, cleanup: @escaping () -> Void) -> Never {
    let sampleRate = explicitSampleRate ?? getDeviceSampleRate(deviceID)
    let writer = PcmWriter()
    var ioProcID: AudioDeviceIOProcID?

    let status = AudioDeviceCreateIOProcIDWithBlock(&ioProcID, deviceID, nil) { _, inInputData, _, _, _ in
        let mono = extractMonoFloat(from: inInputData)
        if !mono.isEmpty {
            writer.pushMonoFloat(mono, sampleRate: sampleRate)
        }
    }
    guard status == noErr, let procID = ioProcID else {
        fputs("ERROR: AudioDeviceCreateIOProcID failed (OSStatus \(status))\n", stderr)
        cleanup()
        exit(2)
    }

    let startStatus = AudioDeviceStart(deviceID, procID)
    guard startStatus == noErr else {
        fputs("ERROR: AudioDeviceStart failed (OSStatus \(startStatus))\n", stderr)
        AudioDeviceDestroyIOProcID(deviceID, procID)
        cleanup()
        exit(3)
    }

    signal(SIGTERM, SIG_IGN)
    signal(SIGINT, SIG_IGN)
    let termSrc = DispatchSource.makeSignalSource(signal: SIGTERM, queue: .main)
    let intSrc = DispatchSource.makeSignalSource(signal: SIGINT, queue: .main)
    let shutdown: () -> Void = {
        AudioDeviceStop(deviceID, procID)
        AudioDeviceDestroyIOProcID(deviceID, procID)
        cleanup()
        exit(0)
    }
    termSrc.setEventHandler(handler: shutdown)
    intSrc.setEventHandler(handler: shutdown)
    termSrc.resume()
    intSrc.resume()

    dispatchMain()
}

func captureSystemAudio() -> Never {
    guard #available(macOS 14.2, *) else {
        fputs("ERROR: Native CoreAudio System Audio Tap requires macOS 14.2+\n", stderr)
        exit(10)
    }

    let tapDesc = CATapDescription(monoGlobalTapButExcludeProcesses: [])
    tapDesc.name = "Glyphix System Audio Tap"
    tapDesc.muteBehavior = .unmuted
    tapDesc.isPrivate = true

    var tapID = AudioObjectID(kAudioObjectUnknown)
    let tapStatus = AudioHardwareCreateProcessTap(tapDesc, &tapID)
    guard tapStatus == noErr, tapID != kAudioObjectUnknown else {
        fputs("ERROR: AudioHardwareCreateProcessTap failed (OSStatus \(tapStatus)). Grant 'System Audio Recording' in System Settings -> Privacy & Security -> Screen & System Audio Recording.\n", stderr)
        exit(11)
    }

    let tapUID = tapDesc.uuid.uuidString
    let aggUID = "com.glyphix.tap.\(UUID().uuidString)"
    let aggDict: [String: Any] = [
        kAudioAggregateDeviceNameKey: "Glyphix System Tap Aggregate",
        kAudioAggregateDeviceUIDKey: aggUID,
        kAudioAggregateDeviceIsPrivateKey: true,
        kAudioAggregateDeviceIsStackedKey: false,
        kAudioAggregateDeviceTapAutoStartKey: true,
        kAudioAggregateDeviceTapListKey: [
            [
                kAudioSubTapDriftCompensationKey: true,
                kAudioSubTapUIDKey: tapUID
            ]
        ]
    ]

    var aggDeviceID = AudioObjectID(kAudioObjectUnknown)
    let aggStatus = AudioHardwareCreateAggregateDevice(aggDict as CFDictionary, &aggDeviceID)
    guard aggStatus == noErr, aggDeviceID != kAudioObjectUnknown else {
        fputs("ERROR: AudioHardwareCreateAggregateDevice failed (OSStatus \(aggStatus))\n", stderr)
        AudioHardwareDestroyProcessTap(tapID)
        exit(12)
    }

    // Prefer the tap's actual sample rate when available
    var fmt = AudioStreamBasicDescription()
    var fmtSize = UInt32(MemoryLayout<AudioStreamBasicDescription>.size)
    var fmtAddr = AudioObjectPropertyAddress(
        mSelector: kAudioTapPropertyFormat,
        mScope: kAudioObjectPropertyScopeGlobal,
        mElement: kAudioObjectPropertyElementMain
    )
    let tapRate: Double = (AudioObjectGetPropertyData(tapID, &fmtAddr, 0, nil, &fmtSize, &fmt) == noErr && fmt.mSampleRate > 0)
        ? fmt.mSampleRate : getDeviceSampleRate(aggDeviceID)

    runCaptureOnDevice(aggDeviceID, explicitSampleRate: tapRate) {
        AudioHardwareDestroyAggregateDevice(aggDeviceID)
        AudioHardwareDestroyProcessTap(tapID)
    }
}

func captureInputDevice(uid: String) -> Never {
    var targetID = AudioObjectID(kAudioObjectUnknown)
    if uid == "default" || uid.isEmpty {
        targetID = getDefaultInputDeviceID()
    } else {
        for id in getAllAudioDevices() {
            if getStringProperty(id, selector: kAudioDevicePropertyDeviceUID) == uid {
                targetID = id
                break
            }
        }
    }
    guard targetID != kAudioObjectUnknown else {
        fputs("ERROR: CoreAudio input device '\(uid)' not found\n", stderr)
        exit(20)
    }
    runCaptureOnDevice(targetID) {}
}

let args = CommandLine.arguments
if args.count >= 2 && args[1] == "--list" {
    listDevices()
    exit(0)
} else if args.count >= 3 && args[1] == "--capture" {
    let spec = args[2]
    if spec == "system" {
        captureSystemAudio()
    } else if spec.hasPrefix("dev:") {
        captureInputDevice(uid: String(spec.dropFirst(4)))
    } else {
        captureInputDevice(uid: spec)
    }
} else {
    fputs("Usage: glyphix-mac-audio --list | --capture system | --capture dev:<uid>\n", stderr)
    exit(1)
}
