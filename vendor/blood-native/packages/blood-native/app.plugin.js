const {
  createRunOncePlugin,
  withAndroidManifest,
  withGradleProperties,
  withPodfileProperties,
  withXcodeProject,
} = require('expo/config-plugins')
const { name, version } = require('./package.json')

const IOS = '17.0'
const ANDROID = 28

const atLeast = (value, floor) => (Number.parseFloat(value ?? '0') >= Number.parseFloat(floor) ? value : floor)

function withIos(config) {
  config = withPodfileProperties(config, (next) => {
    next.modResults['ios.deploymentTarget'] = atLeast(next.modResults['ios.deploymentTarget'], IOS)
    return next
  })
  return withXcodeProject(config, (next) => {
    for (const entry of Object.values(next.modResults.pbxXCBuildConfigurationSection())) {
      const settings = entry.buildSettings
      if (!settings?.IPHONEOS_DEPLOYMENT_TARGET) continue
      settings.IPHONEOS_DEPLOYMENT_TARGET = atLeast(settings.IPHONEOS_DEPLOYMENT_TARGET, IOS)
    }
    return next
  })
}

function setProperty(properties, key, value) {
  const found = properties.find((item) => item.type === 'property' && item.key === key)
  if (found) found.value = value
  else properties.push({ type: 'property', key, value })
}

// Android makes a new activity for every change that is not named here, and State begins anew with it. A Bluetooth keyboard that connects
// or falls asleep is such a change (navigation), up to Android 16.
const HANDLED = ['fontScale', 'navigation', 'touchscreen', 'locale', 'layoutDirection', 'fontWeightAdjustment', 'colorMode']

function withAndroid(config) {
  config = withGradleProperties(config, (next) => {
    const found = next.modResults.find((item) => item.key === 'android.minSdkVersion')
    setProperty(next.modResults, 'android.minSdkVersion', String(atLeast(found?.value, ANDROID)))
    return next
  })
  return withAndroidManifest(config, (next) => {
    for (const activity of next.modResults.manifest.application?.[0]?.activity ?? []) {
      const changes = activity.$['android:configChanges']
      if (changes) activity.$['android:configChanges'] = [...new Set([...changes.split('|'), ...HANDLED])].join('|')
      // A field keeps the focus when its keyboard closes, and Android would open the keyboard for it at every return to the app.
      const input = activity.$['android:windowSoftInputMode']
      if (input && !/state/.test(input)) activity.$['android:windowSoftInputMode'] = `${input}|stateHidden`
    }
    return next
  })
}

module.exports = createRunOncePlugin((config) => withAndroid(withIos(config)), name, version)
