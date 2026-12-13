//! Android audio output for librespot's decoded PCM packets.
//!
//! AAudio is available from API 26, the app's minimum SDK. This sink runs on
//! librespot's playback thread and never writes audio on the Android UI thread.

use std::ffi::c_void;
use std::ptr;

use librespot_playback::audio_backend::{Sink, SinkError, SinkResult};
use librespot_playback::convert::Converter;
use librespot_playback::decoder::AudioPacket;
use librespot_playback::mixer::VolumeGetter;

use crate::resample::Resampler;

const SAMPLE_RATE: i32 = 44_100;
const CHANNELS: i32 = 2;
const PCM_I16: i32 = 1;
const WRITE_TIMEOUT_NS: i64 = 1_000_000_000;

#[repr(C)]
struct AAudioStreamBuilder {
    _opaque: [u8; 0],
}

#[repr(C)]
struct AAudioStream {
    _opaque: [u8; 0],
}

#[link(name = "aaudio")]
unsafe extern "C" {
    fn AAudio_createStreamBuilder(builder: *mut *mut AAudioStreamBuilder) -> i32;
    fn AAudioStreamBuilder_delete(builder: *mut AAudioStreamBuilder) -> i32;
    fn AAudioStreamBuilder_setSampleRate(builder: *mut AAudioStreamBuilder, sample_rate: i32);
    fn AAudioStreamBuilder_setChannelCount(builder: *mut AAudioStreamBuilder, channels: i32);
    fn AAudioStreamBuilder_setFormat(builder: *mut AAudioStreamBuilder, format: i32);
    fn AAudioStreamBuilder_openStream(
        builder: *mut AAudioStreamBuilder,
        stream: *mut *mut AAudioStream,
    ) -> i32;
    fn AAudioStream_getSampleRate(stream: *mut AAudioStream) -> i32;
    fn AAudioStream_getChannelCount(stream: *mut AAudioStream) -> i32;
    fn AAudioStream_getFormat(stream: *mut AAudioStream) -> i32;
    fn AAudioStream_requestStart(stream: *mut AAudioStream) -> i32;
    fn AAudioStream_requestStop(stream: *mut AAudioStream) -> i32;
    fn AAudioStream_close(stream: *mut AAudioStream) -> i32;
    fn AAudioStream_write(
        stream: *mut AAudioStream,
        buffer: *const c_void,
        frames: i32,
        timeout_ns: i64,
    ) -> i32;
}

struct Output {
    stream: *mut AAudioStream,
    sample_rate: u32,
}

impl Output {
    fn open() -> SinkResult<Self> {
        let mut builder = ptr::null_mut();
        let result = unsafe { AAudio_createStreamBuilder(&mut builder) };
        if result < 0 || builder.is_null() {
            return Err(SinkError::ConnectionRefused(format!(
                "AAudio builder failed: {result}"
            )));
        }
        unsafe {
            AAudioStreamBuilder_setSampleRate(builder, SAMPLE_RATE);
            AAudioStreamBuilder_setChannelCount(builder, CHANNELS);
            AAudioStreamBuilder_setFormat(builder, PCM_I16);
        }
        let mut stream = ptr::null_mut();
        let result = unsafe { AAudioStreamBuilder_openStream(builder, &mut stream) };
        unsafe { AAudioStreamBuilder_delete(builder) };
        if result < 0 || stream.is_null() {
            return Err(SinkError::ConnectionRefused(format!(
                "AAudio stream failed: {result}"
            )));
        }
        let sample_rate = unsafe { AAudioStream_getSampleRate(stream) };
        let output = Self {
            stream,
            sample_rate: sample_rate.max(0) as u32,
        };
        let matches_format = unsafe {
            sample_rate > 0
                && AAudioStream_getChannelCount(stream) == CHANNELS
                && AAudioStream_getFormat(stream) == PCM_I16
        };
        if !matches_format {
            return Err(SinkError::InvalidParams(
                "AAudio did not provide stereo PCM16 output".into(),
            ));
        }
        let result = unsafe { AAudioStream_requestStart(stream) };
        if result < 0 {
            return Err(SinkError::StateChange(format!(
                "AAudio start failed: {result}"
            )));
        }
        Ok(output)
    }

    fn write(&mut self, samples: &[i16]) -> SinkResult<()> {
        if samples.len() % CHANNELS as usize != 0 {
            return Err(SinkError::InvalidParams(
                "PCM packet does not contain complete stereo frames".into(),
            ));
        }
        let mut remaining = samples.len() / CHANNELS as usize;
        let mut offset = 0;
        while remaining > 0 {
            let frames = remaining.min(i32::MAX as usize) as i32;
            let result = unsafe {
                AAudioStream_write(
                    self.stream,
                    samples[offset..].as_ptr().cast(),
                    frames,
                    WRITE_TIMEOUT_NS,
                )
            };
            if result <= 0 {
                return Err(SinkError::OnWrite(format!(
                    "AAudio write failed or timed out: {result}"
                )));
            }
            remaining -= result as usize;
            offset += result as usize * CHANNELS as usize;
        }
        Ok(())
    }
}

impl Drop for Output {
    fn drop(&mut self) {
        unsafe {
            AAudioStream_requestStop(self.stream);
            AAudioStream_close(self.stream);
        }
    }
}

/// A librespot sink using Android's native shared audio output.
pub struct AndroidSink {
    output: Option<Output>,
    resampler: Option<Resampler>,
    volume: Box<dyn VolumeGetter + Send>,
}

impl AndroidSink {
    pub fn new(volume: Box<dyn VolumeGetter + Send>) -> Self {
        Self {
            output: None,
            resampler: None,
            volume,
        }
    }
}

impl Sink for AndroidSink {
    fn start(&mut self) -> SinkResult<()> {
        if self.output.is_none() {
            let output = Output::open()?;
            self.resampler =
                Resampler::new(SAMPLE_RATE as u32, output.sample_rate, CHANNELS as usize);
            self.output = Some(output);
        }
        Ok(())
    }

    fn stop(&mut self) -> SinkResult<()> {
        self.output = None;
        self.resampler = None;
        Ok(())
    }

    fn write(&mut self, packet: AudioPacket, converter: &mut Converter) -> SinkResult<()> {
        let samples = packet
            .samples()
            .map_err(|error| SinkError::OnWrite(error.to_string()))?;
        self.start()?;
        let gain = self.volume.attenuation_factor().clamp(0.0, 1.0);
        let mut output_samples = converter.f64_to_f32(samples);
        if gain != 1.0 {
            for sample in &mut output_samples {
                *sample *= gain as f32;
            }
        }
        if let Some(resampler) = &mut self.resampler {
            output_samples = resampler.process(&output_samples);
        }
        let converted: Vec<f64> = output_samples.iter().map(|sample| *sample as f64).collect();
        let pcm = converter.f64_to_s16(&converted);
        self.output
            .as_mut()
            .ok_or_else(|| SinkError::NotConnected("AAudio is not open".into()))?
            .write(&pcm)
    }
}
