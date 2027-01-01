// O estilo do equalizador que combina com cada música, com as mesmas regras de Genres.kt.
import { GENRES, ROCK_STYLES } from './library.js'

/** Como as variações do rock aparecem nos arquivos. A ordem importa. */
export const ROCK_PHRASES = [
  ['Rock cristão', 'christian rock,christian metal,christian metalcore,christian hardcore,christian punk,rock cristao,metal cristao,rock gospel,gospel rock'],
  ['Nu metal', 'nu metal,numetal,nu metalcore'],
  ['Rap metal', 'rap metal'],
  ['Trap metal', 'trap metal'],
  ['Rap rock', 'rap rock,rapcore,rock rap'],
  ['Metal alternativo', 'alternative metal,alt metal,metal alternativo'],
  ['Metal progressivo', 'progressive metal,prog metal,metal progressivo'],
  ['Metal sinfônico', 'symphonic metal,metal sinfonico'],
  ['Metal gótico', 'gothic metal,goth metal,metal gotico'],
  ['Metal industrial', 'industrial metal,metal industrial'],
  ['Black metal', 'black metal'],
  ['Death metal', 'death metal'],
  ['Thrash metal', 'thrash metal,speed metal'],
  ['Power metal', 'power metal'],
  ['Doom metal', 'doom metal,sludge metal,stoner metal'],
  ['Folk metal', 'folk metal,viking metal'],
  ['Funk rock', 'funk rock,funk metal'],
  ['Glam rock', 'glam rock,glam metal,hair metal'],
  ['Heavy metal', 'heavy metal'],
  ['Post-hardcore', 'post hardcore'],
  ['Post-grunge', 'post grunge'],
  ['Post-punk', 'post punk'],
  ['Post-rock', 'post rock'],
  ['Pop punk', 'pop punk,punk pop'],
  ['Punk', 'punk rock'],
  ['J-rock', 'j rock,jrock,japanese rock,visual kei'],
  ['Rock alternativo', 'alternative rock,alternativerock,alt rock,rock alternativo'],
  ['Indie rock', 'indie rock,rock indie'],
  ['Pop rock', 'pop rock,poprock,rock pop,soft rock,piano rock'],
  ['Hard rock', 'hard rock,hardrock,arena rock'],
  ['Rock clássico', 'classic rock,rock classico'],
  ['Rock progressivo', 'progressive rock,prog rock,art rock,symphonic rock,rock progressivo'],
  ['Rock psicodélico', 'psychedelic rock,acid rock,rock psicodelico'],
  ['Rock gótico', 'gothic rock,goth rock,rock gotico'],
  ['Folk rock', 'folk rock'],
  ['Blues rock', 'blues rock'],
  ['Garage rock', 'garage rock'],
  ['Rock and roll', 'rock and roll,rock n roll,rockabilly'],
  ['Rock nacional', 'rock nacional,brazilian rock,rock brasil,rock brasileiro'],
  ['Hardcore', 'hardcore punk,melodic hardcore'],
]
/** Dizem o gênero em qualquer lugar do texto. A ordem importa. */
export const PHRASES = [
  ['rap de anime', 'Rap de anime'],
  ['rap de animes', 'Rap de anime'],
  ['rap anime', 'Rap de anime'],
  ['anime rap', 'Rap de anime'],
  ['soundtrack', 'Trilha sonora'],
  ['trilha sonora', 'Trilha sonora'],
  ['original score', 'Trilha sonora'],
  ['gospel', 'Gospel'],
  ['worship', 'Gospel'],
  ['louvor', 'Gospel'],
  ['christian', 'Gospel'],
  ['religious', 'Gospel'],
  ['religiosa', 'Gospel'],
  ['children', 'Infantil'],
  ['childrens', 'Infantil'],
  ['kids', 'Infantil'],
  ['infantil', 'Infantil'],
  ['k pop', 'K-pop'],
  ['kpop', 'K-pop'],
  ['korean pop', 'K-pop'],
  ['lo fi', 'Lo-fi'],
  ['lofi', 'Lo-fi'],
  ['chillhop', 'Lo-fi'],
  ['bossa nova', 'Bossa nova'],
  ['mpb', 'MPB'],
  ['musica popular brasileira', 'MPB'],
  ['tropicalia', 'MPB'],
  ['sertanejo', 'Sertanejo'],
  ['sertaneja', 'Sertanejo'],
  ['agronejo', 'Sertanejo'],
  ['piseiro', 'Piseiro'],
  ['pisadinha', 'Piseiro'],
  ['forro', 'Forró'],
  ['axe', 'Axé'],
  ['pagode', 'Pagode'],
  ['samba', 'Samba'],
  ['reggaeton', 'Reggaeton'],
  ['phonk', 'Phonk'],
  ['r and b', 'R&B'],
  ['rnb', 'R&B'],
  ['r n b', 'R&B'],
  ['rhythm and blues', 'R&B'],
  ['drum and bass', 'Eletrônica'],
  ['drum n bass', 'Eletrônica'],
  ['hip hop', 'Rap'],
  ['big band', 'Jazz'],
]
/** Em inglês, o gênero vem no fim: "noise rock" é rock. */
export const WORDS = {
  'Rock': 'rock alternative alternativo alternativa',
  'Metal': 'metal',
  'Punk': 'punk',
  'Grunge': 'grunge',
  'Shoegaze': 'shoegaze',
  'Britpop': 'britpop',
  'Emo': 'emo emocore screamo',
  'Metalcore': 'metalcore',
  'Deathcore': 'deathcore',
  'Metal progressivo': 'djent',
  'Thrash metal': 'thrash',
  'Hardcore': 'hardcore',
  'Pop': 'pop synthpop electropop',
  'Rap': 'rap hiphop drill',
  'Trap': 'trap',
  'Soul': 'soul motown',
  'Funk': 'funk',
  'Blues': 'blues',
  'Jazz': 'jazz swing bebop',
  'Country': 'country americana bluegrass',
  'Folk': 'folk',
  'Indie': 'indie',
  'Reggae': 'reggae ska dub dancehall',
  'Latina': 'latin latino latina salsa bachata cumbia bolero tango flamenco mariachi',
  'Clássica': 'classical classica erudita orchestral opera baroque symphony',
  'Eletrônica': 'electronic electronica eletronica eletronico edm house techno trance dubstep dance eurodance electro ambient synthwave hardstyle disco rave',
}

const comparable = text => text.normalize('NFD').toLowerCase().replace(/[\p{Mn}'’`´]/gu, '').replaceAll('&', ' and ').replace(/[^\p{L}\p{N}]+/gu, ' ').trim()
const known = new Map([...GENRES, 'Rap de anime', ...ROCK_STYLES].map(g => [comparable(g), g]))
const byWord = new Map(Object.entries(WORDS).flatMap(([genre, words]) => words.split(' ').map(w => [w, genre])))
const rockFamily = new Set([...ROCK_STYLES, 'Rock', 'Metal', 'Punk'])

/** O gênero que as pessoas reconhecem em um texto como "Nu Metal" ou "Deep house". */
export function knownGenre(text) {
  const plain = comparable(text), padded = ` ${plain} `
  return known.get(plain) ?? ROCK_PHRASES.find(([, list]) => list.split(',').some(p => padded.includes(` ${p} `)))?.[0]
    ?? PHRASES.find(([p]) => padded.includes(` ${p} `))?.[1] ?? plain.split(' ').reverse().map(w => byWord.get(w)).find(Boolean) ?? null
}

/** "Farol (Acústico)" e "Farol - Acoustic version"; uma música que só se chama "Acústico" não conta. */
function acoustic(title) {
  const short = title.replace(/[([][^()[\]]*[)\]]/g, ' ').replace(/\s[-–—]\s.*(?<!\p{L})(remaster(ed)?|edit|version|versão|mono|stereo|live|ao vivo|remix|mix|acoustic|acústic[ao])(?!\p{L}).*/iu, ' ').replace(/\s(feat|ft|featuring)(?!\p{L}).*/iu, ' ')
  const all = comparable(title), name = comparable(short) || all
  return / (acoustic|acustic[ao]) /.test(` ${all.startsWith(name) ? all.slice(name.length) : all} `)
}

/** Rock, Pop, Eletrônica ou Acústico; nulo quando nenhum estilo combina ou o gênero não é conhecido. */
export function soundStyle(song) {
  if (!song) return null
  if (acoustic(song.title)) return 'Acústico'
  const genre = knownGenre(song.genre ?? '')
  if (rockFamily.has(genre)) return 'Rock'
  if (genre === 'Pop' || genre === 'K-pop') return 'Pop'
  if (['Eletrônica', 'Phonk', 'Lo-fi'].includes(genre)) return 'Eletrônica'
  return ['Folk', 'Bossa nova'].includes(genre) ? 'Acústico' : null
}
