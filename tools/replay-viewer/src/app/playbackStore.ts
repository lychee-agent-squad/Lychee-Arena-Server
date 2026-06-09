export type PlaybackSpeed = 0.5 | 1 | 2 | 4 | 8;

export type PlaybackState = {
  currentFrameIndex: number;
  playing: boolean;
  speed: PlaybackSpeed;
};

export type PlaybackController = {
  getState: () => PlaybackState;
  setPlaying: (playing: boolean) => void;
  setSpeed: (speed: PlaybackSpeed) => void;
  seekFrame: (index: number) => void;
  stepForward: (count?: number) => void;
  stepBackward: (count?: number) => void;
  getFrameIntervalMs: () => number;
};

function clampFrame(index: number, totalFrames: number): number {
  if (totalFrames <= 0) {
    return 0;
  }
  return Math.max(0, Math.min(totalFrames - 1, index));
}

export function createPlaybackController(totalFrames: number): PlaybackController {
  const state: PlaybackState = {
    currentFrameIndex: 0,
    playing: false,
    speed: 1,
  };

  return {
    getState: () => ({ ...state }),
    setPlaying: (playing) => {
      state.playing = playing;
    },
    setSpeed: (speed) => {
      state.speed = speed;
    },
    seekFrame: (index) => {
      state.currentFrameIndex = clampFrame(index, totalFrames);
    },
    stepForward: (count = 1) => {
      state.currentFrameIndex = clampFrame(state.currentFrameIndex + count, totalFrames);
    },
    stepBackward: (count = 1) => {
      state.currentFrameIndex = clampFrame(state.currentFrameIndex - count, totalFrames);
    },
    getFrameIntervalMs: () => 1000 / state.speed,
  };
}
