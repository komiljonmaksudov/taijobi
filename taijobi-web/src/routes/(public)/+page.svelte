<script lang="ts">
	import AutoStories from '$lib/icons/AutoStories.svelte';
	import CloudOff from '$lib/icons/CloudOff.svelte';
	import Dictionary from '$lib/icons/Dictionary.svelte';
	import Draw from '$lib/icons/Draw.svelte';
	import Inventory2 from '$lib/icons/Inventory2.svelte';
	import Translate from '$lib/icons/Translate.svelte';

	// Structured data — helps Google understand we're a software product, not
	// just a generic website. Doesn't directly create sitelinks but feeds the
	// knowledge panel and brand-search ranking.
	// The escaped slash in `<\/script>` is load-bearing: an unescaped one
	// inside this Svelte script block would close it. oxlint misses that
	// context, hence the disable.
	// oxlint-disable no-useless-escape
	const ldScripts =
		'<script type="application/ld+json">' +
		JSON.stringify({
			'@context': 'https://schema.org',
			'@type': 'SoftwareApplication',
			name: 'Taijobi',
			url: 'https://taijobi.com/',
			applicationCategory: 'EducationalApplication',
			operatingSystem: 'Web, iOS, Android (PWA)',
			description:
				'Lokale Vokabel-App für Chinesisch, Englisch und Deutsch. Spaced Repetition, Wörterbücher, offline-first. Kein Konto nötig.',
			inLanguage: ['de', 'zh', 'en'],
			offers: { '@type': 'Offer', price: '0', priceCurrency: 'EUR' },
			image: 'https://taijobi.com/og/default.png'
		}) +
		'<\/script>' +
		'<script type="application/ld+json">' +
		JSON.stringify({
			'@context': 'https://schema.org',
			'@type': 'WebSite',
			name: 'Taijobi',
			url: 'https://taijobi.com/',
			inLanguage: 'de'
		}) +
		'<\/script>';
	// oxlint-enable no-useless-escape
</script>

<svelte:head>
	<title>Taijobi — Vokabeln lernen, offline</title>
	<meta name="description" content="Lokale Vokabel-App für Chinesisch, Englisch und Deutsch. Spaced Repetition, Wörterbücher, offline-first. Kein Konto nötig." />
	<meta property="og:type" content="website" />
	<meta property="og:title" content="Taijobi — Vokabeln lernen, offline" />
	<meta property="og:description" content="Lokale Vokabel-App für Chinesisch, Englisch und Deutsch. Spaced Repetition, Wörterbücher, offline-first." />
	<meta property="og:image" content="https://taijobi.com/og/default.png" />
	<meta property="og:url" content="https://taijobi.com/" />
	<meta name="twitter:card" content="summary_large_image" />
	<meta name="twitter:title" content="Taijobi — Vokabeln lernen, offline" />
	<meta name="twitter:description" content="Lokale Vokabel-App für Chinesisch, Englisch und Deutsch. Offline-first." />
	<meta name="twitter:image" content="https://taijobi.com/og/default.png" />
	<link rel="canonical" href="https://taijobi.com/" />
	{@html ldScripts}
	<style>
		/* Body bg + color come from src/app.css which has html.dark handling.
		   Just set the font here so the landing page doesn't inherit Inter
		   from a stale CSS cache before app.css loads. */
		body { font-family: system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif; margin: 0; }
		.jade-gradient { background: linear-gradient(135deg, #195c37 0%, #2d6a4f 100%); }
	</style>
</svelte:head>

<div class="mx-auto max-w-4xl px-6">
	<!-- Hero -->
	<section class="py-24 text-center">
		<div class="mb-8 inline-flex size-20 items-center justify-center rounded-full bg-primary/10">
			<Translate class="text-5xl text-primary" />
		</div>
		<h1 class="mb-5 text-5xl font-black leading-tight tracking-tight text-slate-900 dark:text-slate-100">
			Vokabeln lernen,<br />auf deinem Gerät.
		</h1>
		<p class="mx-auto max-w-xl text-lg font-medium leading-relaxed text-slate-500 dark:text-slate-400">
			Chinesisch, Englisch, Deutsch — alles in einer App.
			Spaced Repetition, Wörterbücher, offline-first.
			Keine Cloud, kein Konto.
		</p>
	</section>

	<!-- Features -->
	<section class="grid grid-cols-1 gap-5 pb-20 md:grid-cols-3">
		<div class="rounded-3xl bg-white p-7 shadow-sm transition-shadow hover:shadow-md dark:bg-white/5 dark:shadow-none dark:ring-1 dark:ring-white/5">
			<div class="mb-4 flex size-14 items-center justify-center rounded-2xl bg-primary/5 dark:bg-primary/10">
				<AutoStories class="text-2xl text-primary" />
			</div>
			<h3 class="mb-2 text-lg font-extrabold text-slate-900 dark:text-slate-100">Spaced Repetition</h3>
			<p class="text-sm leading-relaxed text-slate-500 dark:text-slate-400">
				FSRS-5 Algorithmus passt Intervalle automatisch an.
				Lerne effizient — wiederhole nur, was du vergisst.
			</p>
		</div>
		<div class="rounded-3xl bg-white p-7 shadow-sm transition-shadow hover:shadow-md dark:bg-white/5 dark:shadow-none dark:ring-1 dark:ring-white/5">
			<div class="mb-4 flex size-14 items-center justify-center rounded-2xl bg-primary/5 dark:bg-primary/10">
				<Dictionary class="text-2xl text-primary" />
			</div>
			<h3 class="mb-2 text-lg font-extrabold text-slate-900 dark:text-slate-100">3 Wörterbücher</h3>
			<p class="text-sm leading-relaxed text-slate-500 dark:text-slate-400">
				CC-CEDICT (124k Chinesisch), Wiktionary Englisch (166k)
				und Deutsch. Nachschlagen und sofort lernen.
			</p>
		</div>
		<div class="rounded-3xl bg-white p-7 shadow-sm transition-shadow hover:shadow-md dark:bg-white/5 dark:shadow-none dark:ring-1 dark:ring-white/5">
			<div class="mb-4 flex size-14 items-center justify-center rounded-2xl bg-primary/5 dark:bg-primary/10">
				<CloudOff class="text-2xl text-primary" />
			</div>
			<h3 class="mb-2 text-lg font-extrabold text-slate-900 dark:text-slate-100">Offline-first</h3>
			<p class="text-sm leading-relaxed text-slate-500 dark:text-slate-400">
				Alles läuft lokal. SQLite im Browser, OPFS-Speicher.
				Funktioniert ohne Internet. Kein Server, kein Konto.
			</p>
		</div>
	</section>

	<!-- More features -->
	<section class="grid grid-cols-1 gap-5 pb-20 md:grid-cols-2">
		<a
			href="/marketplace"
			class="group rounded-3xl bg-white p-7 shadow-sm transition-shadow hover:shadow-md dark:bg-white/5 dark:shadow-none dark:ring-1 dark:ring-white/5"
		>
			<div class="mb-4 flex size-14 items-center justify-center rounded-2xl bg-primary/5 dark:bg-primary/10">
				<Inventory2 class="text-2xl text-primary" />
			</div>
			<h3 class="mb-2 text-lg font-extrabold text-slate-900 dark:text-slate-100">Pakete-Marktplatz</h3>
			<p class="text-sm leading-relaxed text-slate-500 dark:text-slate-400">
				HSK 1-6, Lóng neu, Community-Decks und Wörterbücher.
				Importiere auch Anki/Quizlet CSVs.
			</p>
			<p class="mt-3 text-sm font-medium text-primary transition-transform group-hover:translate-x-1 dark:text-accent">
				Pakete durchsuchen →
			</p>
		</a>
		<div class="rounded-3xl bg-white p-7 shadow-sm transition-shadow hover:shadow-md dark:bg-white/5 dark:shadow-none dark:ring-1 dark:ring-white/5">
			<div class="mb-4 flex size-14 items-center justify-center rounded-2xl bg-primary/5 dark:bg-primary/10">
				<Draw class="text-2xl text-primary" />
			</div>
			<h3 class="mb-2 text-lg font-extrabold text-slate-900 dark:text-slate-100">Strichfolge & Zerlegung</h3>
			<p class="text-sm leading-relaxed text-slate-500 dark:text-slate-400">
				9.500 chinesische Zeichen mit Strichanimation,
				Radikalzerlegung und Etymologie.
			</p>
		</div>
	</section>

	<!-- Tech -->
	<section class="pb-16 text-center">
		<p class="text-xs font-bold uppercase tracking-widest text-slate-400 dark:text-slate-500">
			Powered by Zig + SQLite + Svelte
		</p>
	</section>

	<!-- CTA -->
	<section class="pb-20 text-center">
		<a
			href="/home"
			class="jade-gradient inline-block rounded-full px-10 py-4 text-lg font-extrabold text-white shadow-lg shadow-primary/20 transition-opacity hover:opacity-90"
		>
			Taijobi ausprobieren
		</a>
	</section>

	<!-- Mobile Apps -->
	<section class="mx-auto max-w-md pb-24">
		<div class="rounded-3xl bg-white p-7 text-center shadow-sm transition-shadow hover:shadow-md dark:bg-white/5 dark:shadow-none dark:ring-1 dark:ring-white/5">
			<div class="mx-auto mb-4 flex size-14 items-center justify-center rounded-2xl bg-primary/5 dark:bg-primary/10">
				<svg xmlns="http://www.w3.org/2000/svg" width="1.75em" height="1.75em" viewBox="0 0 24 24" fill="currentColor" class="text-primary">
					<path d="M17.05 20.28c-.98.95-2.05.8-3.08.35-1.09-.46-2.09-.48-3.24 0-1.44.62-2.2.44-3.06-.35C2.79 15.25 3.51 7.59 9.05 7.31c1.35.07 2.29.74 3.08.8 1.18-.24 2.31-.93 3.57-.84 1.51.12 2.65.72 3.4 1.8-3.12 1.87-2.38 5.98.48 7.13-.57 1.5-1.31 2.99-2.54 4.09zM12.03 7.25c-.15-2.23 1.66-4.07 3.74-4.25.29 2.58-2.34 4.5-3.74 4.25z"/>
				</svg>
			</div>
			<h3 class="mb-2 text-lg font-extrabold text-slate-900 dark:text-slate-100">iOS – TestFlight</h3>
			<p class="mx-auto mb-5 max-w-sm text-sm leading-relaxed text-slate-500 dark:text-slate-400">
				Native SwiftUI-App, gleicher Zig-Kern wie die Web-Version.
				Teste die Beta direkt auf deinem iPhone.
			</p>
			<a
				href="https://testflight.apple.com/join/yVg7uDde"
				class="inline-block rounded-full bg-primary px-6 py-2.5 text-sm font-extrabold text-white transition-opacity hover:opacity-90"
				target="_blank"
				rel="noopener noreferrer"
			>
				TestFlight beitreten
			</a>
			<p class="mt-3 text-xs leading-relaxed text-slate-400 dark:text-slate-500">
				Erfordert iOS 17+ und die TestFlight-App von Apple.
			</p>
		</div>
	</section>
</div>

<!-- Footer -->
<footer class="border-t border-slate-100 px-6 py-8 text-center text-xs font-medium text-slate-400 dark:border-white/5 dark:text-slate-500">
	<p>
		© {new Date().getFullYear()} Taijobi ·
		<a href="/changelog" class="font-bold hover:underline">Was ist neu?</a>
		·
		<a href="https://github.com/milimyname/taijobi" class="font-bold hover:underline" target="_blank" rel="noopener noreferrer">
			GitHub
		</a>
	</p>
</footer>
