/**
 * Command palette action registry.
 */
import { goto } from '$app/navigation';
import { themeStore } from './theme.svelte';
import { onboardingStore } from './onboarding.svelte';
import { toastStore } from './toast.svelte';
import { exportCsv } from './wasm';
import { FAQ_ENTRIES } from './commandPalette.svelte';

export interface PaletteAction {
	id: string;
	label: string;
	icon: string;
	group: string;
	keywords: string[];
	handler: () => void | Promise<void>;
	danger?: boolean;
	enabled?: () => boolean;
}

function downloadText(filename: string, content: string, mime = 'text/tab-separated-values'): void {
	const blob = new Blob([content], { type: mime });
	const url = URL.createObjectURL(blob);
	const a = document.createElement('a');
	a.href = url;
	a.download = filename;
	a.click();
	URL.revokeObjectURL(url);
}

async function clearOpfsDir(name: string): Promise<void> {
	if (typeof navigator === 'undefined' || !('storage' in navigator)) return;
	try {
		const root = await navigator.storage.getDirectory();
		await (root as FileSystemDirectoryHandle).removeEntry(name, { recursive: true });
	} catch {
		/* ignore */
	}
}

const FAQ_ACTIONS: PaletteAction[] = FAQ_ENTRIES.map((f) => ({
	id: `faq-${f.id}`,
	label: f.q,
	icon: 'help',
	group: 'FAQ',
	keywords: ['faq', 'hilfe', 'help', ...f.keywords],
	handler: () => goto(`/about#${f.id}`)
}));

export function getActions(): PaletteAction[] {
	return [
		// Navigation
		{
			id: 'nav-home',
			label: 'Start',
			icon: 'home',
			group: 'Navigation',
			keywords: ['start', 'home', 'dashboard'],
			handler: () => goto('/home')
		},
		{
			id: 'nav-drill',
			label: 'Üben',
			icon: 'school',
			group: 'Navigation',
			keywords: ['drill', 'üben', 'practice'],
			handler: () => goto('/drill')
		},
		{
			id: 'nav-packs',
			label: 'Pakete',
			icon: 'inventory_2',
			group: 'Navigation',
			keywords: ['packs', 'pakete'],
			handler: () => goto('/packs')
		},
		{
			id: 'nav-lex',
			label: 'Wörter',
			icon: 'style',
			group: 'Navigation',
			keywords: ['lexicon', 'lexikon', 'wörter', 'dictionary', 'wörterbuch'],
			handler: () => goto('/lexicon')
		},
		{
			id: 'nav-chars',
			label: 'Zeichen',
			icon: 'translate',
			group: 'Navigation',
			keywords: ['characters', 'zeichen'],
			handler: () => goto('/characters')
		},
		{
			id: 'nav-settings',
			label: 'Einstellungen',
			icon: 'settings',
			group: 'Navigation',
			keywords: ['settings', 'einstellungen'],
			handler: () => goto('/settings')
		},
		{
			id: 'nav-about',
			label: 'Über',
			icon: 'info',
			group: 'Navigation',
			keywords: ['about', 'über'],
			handler: () => goto('/about')
		},

		// Drill
		{
			id: 'drill-start',
			label: 'Drill starten',
			icon: 'play_arrow',
			group: 'Drill',
			keywords: ['drill', 'start'],
			handler: () => goto('/drill')
		},
		{
			id: 'drill-mixed',
			label: 'Alles gemischt',
			icon: 'shuffle',
			group: 'Drill',
			keywords: ['mixed', 'gemischt', 'alles'],
			handler: () => goto('/drill?filter=all')
		},

		// Daten
		{
			id: 'data-export-csv',
			label: 'CSV exportieren',
			icon: 'download',
			group: 'Daten',
			keywords: ['csv', 'export', 'tsv'],
			handler: () => {
				try {
					const tsv = exportCsv();
					downloadText('taijobi-export.tsv', tsv);
					toastStore.show('CSV exportiert');
				} catch (e) {
					toastStore.show('Export fehlgeschlagen');
					console.error(e);
				}
			}
		},
		{
			id: 'data-packs',
			label: 'Pakete verwalten',
			icon: 'inventory_2',
			group: 'Daten',
			keywords: ['packs', 'pakete'],
			handler: () => goto('/packs')
		},
		{
			id: 'data-dicts',
			label: 'Wörterbücher installieren',
			icon: 'download',
			group: 'Daten',
			keywords: ['dictionary', 'install', 'wörterbuch', 'pakete'],
			handler: () => goto('/packs?kind=dictionary')
		},

		// Theme
		{
			id: 'theme-light',
			label: 'Hell',
			icon: 'light_mode',
			group: 'Theme',
			keywords: ['light', 'hell', 'theme'],
			handler: () => themeStore.set('light')
		},
		{
			id: 'theme-dark',
			label: 'Dunkel',
			icon: 'dark_mode',
			group: 'Theme',
			keywords: ['dark', 'dunkel', 'theme'],
			handler: () => themeStore.set('dark')
		},
		{
			id: 'theme-system',
			label: 'System',
			icon: 'contrast',
			group: 'Theme',
			keywords: ['system', 'auto', 'theme'],
			handler: () => themeStore.set('system')
		},

		// Onboarding
		{
			id: 'onboarding-restart',
			label: 'Tour erneut zeigen',
			icon: 'explore',
			group: 'Onboarding',
			keywords: ['tour', 'onboarding'],
			handler: () => {
				onboardingStore.reset();
				toastStore.show('Tour zurückgesetzt');
			}
		},

		// Danger Zone
		{
			id: 'danger-clear-dicts',
			label: 'Wörterbuch-Daten löschen',
			icon: 'delete',
			group: 'Danger Zone',
			keywords: ['reset', 'löschen', 'danger', 'dict'],
			danger: true,
			handler: async () => {
				await clearOpfsDir('dictionary-data');
				await clearOpfsDir('chinese-data');
				toastStore.show('Wörterbuch-Daten gelöscht — neu laden');
				setTimeout(() => location.reload(), 800);
			}
		},
		...FAQ_ACTIONS,

		{
			id: 'danger-full-reset',
			label: 'Vollständiger Reset',
			icon: 'delete_forever',
			group: 'Danger Zone',
			keywords: ['reset', 'löschen', 'danger', 'full'],
			danger: true,
			handler: async () => {
				try {
					localStorage.clear();
					sessionStorage.clear();
				} catch {
					/* ignore */
				}
				await clearOpfsDir('dictionary-data');
				await clearOpfsDir('chinese-data');
				try {
					const root = await navigator.storage.getDirectory();
					await (root as FileSystemDirectoryHandle).removeEntry('taijobi.db');
				} catch {
					/* ignore */
				}
				toastStore.show('Vollständiger Reset — neu laden');
				setTimeout(() => location.reload(), 800);
			}
		}
	];
}
