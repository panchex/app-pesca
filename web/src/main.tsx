import { render } from 'preact';
import '@fontsource-variable/figtree';
import './styles.css';
import { App } from './app';

render(<App />, document.getElementById('app')!);
