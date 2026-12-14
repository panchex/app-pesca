import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'cl.apppesca.app',
  appName: 'App de pesca',
  webDir: 'dist',
  android: { allowMixedContent: false },
  plugins: {
    LocalNotifications: { iconColor: '#3fb6d9' },
  },
};

export default config;
