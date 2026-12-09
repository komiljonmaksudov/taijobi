<script lang="ts">
	import Icon from '$lib/icons/Icon.svelte';
	import { themeStore, type Theme } from '$lib/theme.svelte';

	const themeOptions: { value: Theme; label: string; icon: string }[] = [
		{ value: 'light', label: 'Hell', icon: 'light_mode' },
		{ value: 'dark', label: 'Dunkel', icon: 'dark_mode' },
		{ value: 'system', label: 'System', icon: 'contrast' },
	];
</script>

<div class="space-y-6 py-4">
	<!-- Theme -->
	<div>
		<p class="text-[11px] font-bold uppercase tracking-wider text-primary">Erscheinungsbild</p>
		<p class="mt-1 text-sm text-slate-500 dark:text-slate-400">
			Wähle dein bevorzugtes Design.
		</p>
	</div>
	<div class="grid grid-cols-3 gap-2">
		{#each themeOptions as opt (opt.value)}
			<button
				onclick={() => themeStore.set(opt.value)}
				class="flex flex-col items-center gap-1.5 rounded-xl border px-3 py-3 text-sm font-medium transition-colors {themeStore.theme === opt.value
					? 'border-primary bg-primary/10 text-primary'
					: 'border-slate-100 bg-white text-slate-600 hover:bg-slate-50 dark:border-white/5 dark:bg-white/5 dark:text-slate-300 dark:hover:bg-white/10'}"
			>
				<Icon name={opt.icon} class="text-xl" />
				{opt.label}
			</button>
		{/each}
	</div>


	<!-- About link -->
	<a
		href="/about"
		class="flex items-center justify-between rounded-2xl border border-slate-100 bg-white p-4 shadow-sm transition-colors hover:bg-slate-50 dark:border-white/5 dark:bg-white/5 dark:hover:bg-white/10"
	>
		<div>
			<p class="text-sm font-medium text-slate-700 dark:text-slate-200">Über Taijobi</p>
			<p class="mt-0.5 text-xs text-slate-400 dark:text-slate-500">FAQ, Datenschutz, Tech Stack</p>
		</div>
		<svg class="size-4 text-slate-400" fill="none" stroke="currentColor" viewBox="0 0 24 24">
			<path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M9 5l7 7-7 7" />
		</svg>
	</a>
</div>

