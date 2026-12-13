//! Minimal Spotify Connect engine for Android.
//!
//! An OAuth access token is passed in by the Android authorization flow. The
//! engine does not collect a password or access Android's UI thread.

use std::sync::Arc;

use librespot_connect::{ConnectConfig, LoadRequest, LoadRequestOptions, Spirc};
use librespot_core::{
    authentication::Credentials,
    config::{DeviceType, SessionConfig},
    session::Session,
};
use librespot_playback::{
    config::PlayerConfig,
    mixer::{self, Mixer, MixerConfig, NoOpVolume},
    player::Player,
};
use tokio::runtime::{Builder, Runtime};
use tokio::task::JoinHandle;

use crate::audio::AndroidSink;

pub struct Engine {
    runtime: Runtime,
    spirc: Spirc,
    task: JoinHandle<()>,
    _player: Arc<Player>,
    _mixer: Arc<dyn Mixer>,
    _session: Session,
}

impl Engine {
    pub fn connect(
        access_token: String,
        device_name: String,
        device_id: String,
    ) -> Result<Self, String> {
        if access_token.is_empty() || device_name.is_empty() || device_id.is_empty() {
            return Err("A token, device name, and device ID are required".into());
        }
        let runtime = Builder::new_multi_thread()
            .enable_all()
            .build()
            .map_err(|error| error.to_string())?;
        let session = Session::new(
            SessionConfig {
                device_id,
                ..SessionConfig::default()
            },
            None,
        );
        let mixer_builder = mixer::find(Some("softvol"))
            .ok_or_else(|| "The librespot software mixer is unavailable".to_string())?;
        let mixer = mixer_builder(MixerConfig::default()).map_err(|error| error.to_string())?;
        let volume = mixer.get_soft_volume();
        let player = Player::new(
            PlayerConfig::default(),
            session.clone(),
            Box::new(NoOpVolume),
            move || Box::new(AndroidSink::new(volume)),
        );
        let (spirc, task) = runtime
            .block_on(Spirc::new(
                ConnectConfig {
                    name: device_name,
                    device_type: DeviceType::Smartphone,
                    initial_volume: 32768,
                    ..ConnectConfig::default()
                },
                session.clone(),
                Credentials::with_access_token(access_token),
                Arc::clone(&player),
                Arc::clone(&mixer),
            ))
            .map_err(|error| error.to_string())?;
        let task = runtime.spawn(task);
        Ok(Self {
            runtime,
            spirc,
            task,
            _player: player,
            _mixer: mixer,
            _session: session,
        })
    }

    pub fn play(&self) -> Result<(), String> {
        self.spirc.play().map_err(|error| error.to_string())
    }

    pub fn pause(&self) -> Result<(), String> {
        self.spirc.pause().map_err(|error| error.to_string())
    }

    pub fn play_uri(&self, uri: String) -> Result<(), String> {
        if !uri.starts_with("spotify:") {
            return Err("Enter a Spotify URI".into());
        }
        self.spirc.activate().map_err(|error| error.to_string())?;
        self.spirc
            .load(LoadRequest::from_context_uri(
                uri,
                LoadRequestOptions {
                    start_playing: true,
                    ..LoadRequestOptions::default()
                },
            ))
            .map_err(|error| error.to_string())
    }

    pub fn shutdown(self) -> Result<(), String> {
        self.spirc.shutdown().map_err(|error| error.to_string())
    }
}

impl Drop for Engine {
    fn drop(&mut self) {
        self.task.abort();
    }
}
