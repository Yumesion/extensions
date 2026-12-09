# Yume Extensions

Dépôt d'extensions de sources de manga pour **Scan Yume** (fork de Mihon / Tachiyomi).

## Ajouter ce dépôt dans l'app

Dans **Scan Yume** → **Parcourir** → **Sources** → **Extensions** → **⋮** → **Dépôts d'extensions**, ajoute :

```
https://raw.githubusercontent.com/Yumesion/extensions/main/index.json
```

## Extensions disponibles

| Extension | Langue | Version | Contenu | Site |
|---|---|---|---|---|
| **Astral-Manga (non officiel)** | 🇫🇷 Français | 1.6.1 | SAFE | astral-manga.fr |
| **Aniverse** | 🇫🇷 Français | 1.6.1 | SAFE | aniverse.fr |
| **Poseidon Scan (non officiel)** | 🇫🇷 Français | 1.6.1 | SAFE | poseidon-scans.net |
| **Banchan Scan** | 🇫🇷 Français | 1.6.11 | SAFE (SFW, section +18 ignorée) | banchanscan.fr |
| **Black Army** | 🇫🇷 Français | 1.6.1 | SAFE (chapitres VIP masqués) | blackarmy.fr |
| **Meraki Scans** | 🇫🇷 Français | 1.6.2 | SAFE (SFW uniquement) | merakiscans.net |
| **ScanManga (non officiel)** | 🇫🇷 Français | 1.6.9 | MIXED | scan-manga.com |
| **Solaris Scans** | 🇫🇷 Français | 1.6.2 | SAFE (SFW uniquement) | solaris-scans.fr |
| **Yurei Scan** | 🇫🇷 Français | 1.6.2 | MIXED (SFW + 18+) | yurei-scan.fr |
| **Celestial Scan** | 🇫🇷 Français | 1.6.3 | MIXED | celestial-scan.com |
| **Nebula Scans** | 🇫🇷 Français | 1.6.1 | MIXED | www.nebula-scans.kdns.fr |
| **Noble Scans** | 🇫🇷 Français | 1.6.1 | NSFW | noble-scans.com |

## Notes par extension

- **Astral-Manga (non officiel)** : **migrée en `KeiSource` libVersion 1.6**. Corrige le retry du payload Next.js RSC (l'officiel utilisait un `?_timestamp` qui casse le RSC → liste vide) en forçant seulement `Cache-Control: no-cache`.
- **Aniverse** : **migrée en `KeiSource` libVersion 1.6**. Ancien **Raijin Scan**, site migré vers `aniverse.fr`. Catalogue `/api/manga` (JSON), fiche + chapitres via le RSC Next.js, lecteur via les images `cdn.onefy.me`. Recherche via AniList (GraphQL) avec slugify du titre (certains titres hors catalogue peuvent renvoyer une fiche vide).
- **Poseidon Scan (non officiel)** : **migrée en `KeiSource` libVersion 1.6** (anciennement `HttpSource` 1.4). Corrige le parsing du **Populaire** cassé par la refonte du site (les mangas sont désormais imbriqués sous `initialData → manga`). Champs `description`/`status` passés en nullable (défensif). Chapitres premium **masqués uniquement pendant leur période payante** (la date `premiumUntil` est dans le futur) — une fois la date passée, le chapitre redevient **visible et lisible** (le site laisse `isPremium=true` même après expiration, ce qui masquait à tort des chapitres gratuits).
- **Banchan Scan** : site sous Cloudflare (blocage des IP datacenter, d'où une analyse via proxy) — l'accès fonctionne depuis une IP résidentielle française. La recherche est côté client (pas d'endpoint serveur) → filtrage local du catalogue. La section `/adult` (18+) est ignorée.
- **Black Army** : les chapitres « Fast Pass » (VIP) sont masqués. Le site a une recherche texte cassée (titres sans lien) → navigation par le catalogue.
- **Meraki Scans** : la recherche du site est cassée côté serveur (API `/api/search/` → 500) → navigation par le catalogue uniquement. La section 18+ (`/nsfw/`) est verrouillée derrière un login, donc inaccessible.
- **ScanManga (non officiel)** : **migrée en `KeiSource` libVersion 1.6**. Source « non officielle » (le site casse activement les scrapers). Lecteur protégé par anti-bot LEL (fingerprint GPU + tokens) ; lecture validée sur IP française. Peut se dégrader si le site durcit sa protection.
- **Solaris Scans** : le « Mode 18+ » du site n'est pas activé → contenu classique (SFW) uniquement.
- **Yurei Scan** : contenu mixte (SFW + 18+ selon les œuvres du site).
- **Celestial Scan** : plateforme Node/Express sans anti-bot — lecteur en images directes (`/img/chapters/...`). Catalogue `/catalogue` (pagination `?page=`), recherche `?search=`, fiche + chapitres simples. Héberge plusieurs teams (dont Yurei Scan).
- **Nebula Scans** : SPA Vite adossée à **Supabase** — les données (œuvres, chapitres, pages) sont lues via l'API REST PostgREST publique (`/rest/v1/series`, `/rest/v1/chapters`) avec la clé anon embarquée dans le client. Recherche serveur `ilike` sur le titre, lecteur en images directes (raw.githubusercontent / catbox).
- **Noble Scans** : Next.js App Router — catalogue (`/catalogue?sort=popularity|new&page=&search=`) et fiche server-rendered (HTML parsé au jsoup), lecteur en payload RSC (`"pages"` extrait via `extractNextJs`). Dates de chapitres relatives (« Il y a 2 jours ») converties en timestamp. Contenu adulte (manhwa 18+).

## Structure

- `index.json` — index des extensions (format `NetworkExtensionStore`)
- `apk/` — APK compilés
- `icon-*.png` — icônes des extensions
- `src/fr/<source>/` — code source (toutes les extensions en `KeiSource` libVersion 1.6)

## Développement

Les extensions sont compilées via le build system keiyoushi (`extensions-source`).
Le code source est fourni ici pour référence et versionning.
