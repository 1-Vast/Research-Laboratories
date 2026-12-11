<script setup lang="ts">
defineProps<{ name: string }>()

const paths: Record<string, string> = {
  dashboard: 'M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z',
  projects: 'M3 7a2 2 0 0 1 2-2h5l2 2h7a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z',
  tasks: 'M8 4H5a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2h-3 M8 3h8v4H8z M8 14l3 3 5-6',
  labs: 'M4 21V5a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v16 M8 7h2 M14 7h2 M8 11h2 M14 11h2 M10 21v-5h4v5 M2 21h20',
  resources: 'M5 4h14a2 2 0 0 1 2 2v13a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z M7 2v4 M17 2v4 M3 9h18 M12 12v5h4',
  users: 'M16 21v-2a4 4 0 0 0-4-4H7a4 4 0 0 0-4 4v2 M13.5 7.5a4 4 0 1 1-8 0 4 4 0 0 1 8 0 M18 4a4 4 0 0 1 0 7.5 M21 21v-2a4 4 0 0 0-2-3.5',
  roles: 'M12 3l8 3v6c0 4-3 7-8 9-5-2-8-5-8-9V6z M8.5 12l2.5 2.5 4.5-5',
  audit: 'M6 3h8l4 4v12a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z M14 3v5h4 M8 12h6 M8 16h6',
  arrow: 'M6 18L18 6 M9 6h9v9',
}
</script>

<template>
  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.65"
       stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" focusable="false">
    <path :d="paths[name]" />
  </svg>
</template>
