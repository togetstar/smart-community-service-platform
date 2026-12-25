<script setup lang="ts">
defineProps<{ stage?: string; happy?: boolean }>()
</script>

<template>
  <div class="garden" aria-hidden="true">
    <svg viewBox="0 0 380 330" fill="none">
      <circle cx="276" cy="72" r="33" fill="#ffe1a3"/>
      <path d="M35 81Q41 66 56 69C63 44 96 46 101 70Q121 65 129 81Z M233 116Q239 104 251 106C254 88 282 86 288 105Q303 103 308 116Z" fill="#fff" opacity=".87"/>
      <path d="M0 229Q100 158 217 211Q317 172 380 194V330H0Z" fill="#b6deca"/>
      <path d="M0 250Q118 199 235 235T380 230V330H0Z" fill="#88c4a6"/>
      <ellipse cx="193" cy="276" rx="117" ry="14" fill="#49937c" opacity=".38"/>
      <g stroke="#577c68" stroke-width="3" stroke-linecap="round">
        <path d="M53 263l-4-13m4 13 9-10m250 15-3-12m3 12 8-7M89 227l-7-11m7 11 4-14"/>
      </g>
      <g v-for="(pos,i) in [[53,245],[320,252],[283,297],[106,304]]" :key="i" :transform="'translate('+pos.join(' ')+')'">
        <path v-for="n in 5" :key="n" :transform="'rotate('+n*72+')'" d="M0 0C-12-10 9-16 0 0" fill="white"/>
        <circle r="3.5" fill="#f7b745"/>
      </g>
      <g stroke="#693e34" stroke-linejoin="round" stroke-linecap="round" stroke-width="4">
        <path d="M225 254C309 273 290 189 269 211" stroke-width="31"/>
        <path d="M225 254C309 273 290 189 269 211" stroke="#ffad5c" stroke-width="23"/>
        <path d="M270 246l15 9m-30 2 8 15" stroke="#db793b" stroke-width="7"/>
        <path d="M148 186Q108 254 136 271L231 271Q260 257 223 186" fill="#ffad5c"/>
        <ellipse cx="186" cy="239" rx="35" ry="31" fill="#fff6e3" stroke="none"/>
        <path d="M138 254Q166 248 167 274Q138 281 127 272Q124 261 138 254ZM233 254Q206 248 205 274Q234 281 245 272Q248 261 233 254Z" fill="#fff6e3"/>
        <path v-if="stage === '成长' || stage === '成熟'" d="M148 202L223 202L192 236Z" fill="#367e9c"/>
        <path d="M109 140Q101 111 112 80Q133 80 153 104Q184 94 218 104Q241 81 259 80Q272 110 263 140C283 182 250 211 186 211C123 211 89 182 109 140Z" fill="#ffba71"/>
        <path d="M118 121L118 95L139 110M253 121L253 95L233 110" fill="#f18c7a" stroke="none"/>
        <path d="M169 105l4 15m13-18v21m17-18-4 15" stroke="#de813c" stroke-width="8"/>
        <ellipse cx="186" cy="181" rx="49" ry="25" fill="#fff6e3" stroke="none"/>
        <path v-if="happy" d="M141 154q9-13 18 0m54 0q9-13 18 0"/>
        <path v-else d="M151 147v9m70-9v9" stroke-width="9"/>
        <path d="M181 165h10l-5 6Z" fill="#693e34"/>
        <path d="M186 171q-6 12-15 4m15-4q6 12 15 4M121 164l-27-4m26 13-23 5m154-14 27-4m-26 13 23 5" stroke-width="3"/>
        <path d="M131 168h10m90 0h10" stroke="#f18c7a" stroke-width="7"/>
        <path v-if="stage === '成熟'" d="M166 98l-7-29 18 10 9-22 11 22 18-10-7 29Z" fill="#ffda64"/>
      </g>
      <path v-if="happy" d="M291 160C253 134 284 116 291 136C305 116 327 139 291 160" fill="#ed7768"/>
    </svg>
  </div>
</template>

<style scoped>
.garden { display: grid; align-items: end; background: linear-gradient(#cde8f3,#fff7dc 75%); }
svg { display: block; width: 100%; }
@media (max-width: 680px) {
  .garden { background: #d8eef3; }
  svg { max-height: 235px; background: linear-gradient(#d8eef3 58%,#88c4a6 75%); }
}
</style>
