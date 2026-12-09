const palettes = {
  light: {
    colors: ['#2878f0', '#20bfa3', '#f2a33a', '#ef6a7b'],
    text: '#1d2b4d', muted: '#8b98ae', line: '#edf1f7', surface: '#ffffff'
  },
  dark: {
    colors: ['#79a6fa', '#55c7ad', '#e8b765', '#e98999'],
    text: '#eef0f4', muted: '#aab2be', line: '#3b414c', surface: '#20242b'
  },
  glass: {
    colors: ['#ffaf7c', '#a7d998', '#eac18a', '#efa1a8'],
    text: '#f7f3ef', muted: '#d0cbd0', line: 'rgba(255,255,255,.24)', surface: 'rgba(34,37,46,.94)'
  },
  midnight: {
    colors: ['#649bff', '#48c6be', '#f0b96a', '#ef789d'],
    text: '#edf5ff', muted: '#a4b8d8', line: '#29446f', surface: '#102442'
  }
}

export function chartTheme(theme) {
  return palettes[theme] || palettes.light
}

export function homeChartTheme(theme) {
  return theme === 'midnight'
    ? { colors: ['#79b4ff', '#478fff', '#a8c7ff', '#ff809c', '#f3be72'], text: '#edf5ff', muted: '#a9bddb', line: '#29466e', surface: '#0d223d' }
    : chartTheme(theme)
}
