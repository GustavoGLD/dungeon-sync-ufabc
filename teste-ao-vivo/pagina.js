// Lê /estado do Observador a cada 250 ms e anima as mudanças: ZooKeeper, partida e terminais.
'use strict';
{
const $ = s => document.querySelector(s);
const esc = v => String(v ?? '').replace(/[&<>"']/g, c => ({'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'})[c]);
const NOMES = {A: 'Ana', B: 'Bruno', C: 'Carla'};
const LETRA = {Ana: 'A', Bruno: 'B', Carla: 'C'};
const CLASSE = {GUERREIRO: 'Guerreiro', MAGO: 'Mago', CLERIGO: 'Clérigo', guerreiro: 'Guerreiro', mago: 'Mago', clerigo: 'Clérigo'};
const FASE = {PREPARACAO: 'Preparação', TURNO_JOGADORES: 'Turno dos jogadores', BAU: 'Baú', FIM: 'Fim de jogo'};
const PREMIO = {ESPADA: 'Espada encantada', POCAO: 'Poção de vida', ARMADURA: 'Armadura encantada'};
const AVATAR = {
  Guerreiro: '<rect x="21" y="5" width="6" height="27" rx="1.5" fill="#dfe3e8"/><rect x="13" y="30" width="22" height="5" rx="2.5" fill="#e8b54a"/><rect x="21.5" y="35" width="5" height="8" rx="1.5" fill="#8a5a2b"/>',
  Mago: '<path d="M24 4 L37 36 H11 Z" fill="#6a5acd"/><rect x="7" y="34" width="34" height="6" rx="3" fill="#4b3f9e"/><path d="M24 15l2 4 4.4.6-3.2 3 .8 4.4-4-2.1-4 2.1.8-4.4-3.2-3 4.4-.6z" fill="#e8b54a"/>',
  'Clérigo': '<circle cx="24" cy="24" r="16" fill="none" stroke="#e8b54a" stroke-width="3"/><rect x="21" y="11" width="6" height="26" rx="1.5" fill="#f3eee2"/><rect x="13" y="18" width="22" height="6" rx="1.5" fill="#f3eee2"/>',
  '': '<circle cx="24" cy="18" r="8" fill="#5d6870"/><path d="M9 43c2-10 8-14 15-14s13 4 15 14z" fill="#5d6870"/>'
};
const COROA = '<svg class="coroa" viewBox="0 0 24 16" aria-hidden="true"><path d="M2 15 L3.5 4 L8.5 9 L12 1.5 L15.5 9 L20.5 4 L22 15Z"/></svg>';

let ant = null, ri = 0, ok = 0, falhas = 0, inicio = null, fimEv = null, cenaUl = null, seqVisto = 0;
const T = {}, pend = {A: [], B: [], C: []}, nosEl = new Map(), consumidas = [];

for (const n of ['Ana', 'Bruno', 'Carla']) {
  $('#herois').insertAdjacentHTML('beforeend', `<div class="heroi ausente" id="h-${n}">${COROA}<div class="avatar"><svg viewBox="0 0 48 48"></svg></div><div><span class="letra">${LETRA[n]}</span><span class="nome">${n}</span><span class="classe"></span><div class="hp"><i style="width:0"></i><span>fora do lobby</span></div><div class="tags"></div></div></div>`);
}
for (const p of ['A', 'B', 'C']) {
  $('#terminais').insertAdjacentHTML('beforeend', `<div class="term" id="t${p}"><div class="barra"><span>${p} · ${NOMES[p]}</span><span class="st">sem processo</span></div><pre></pre></div>`);
  T[p] = {pid: null, n: 0, el: $(`#t${p} pre`)};
}

const flutua = (el, txt, cls) => { const s = document.createElement('span'); s.className = 'float ' + cls; s.textContent = txt; el.appendChild(s); setTimeout(() => s.remove(), 1500); };
const reanima = (el, cls) => { el.classList.remove(cls); void el.offsetWidth; el.classList.add(cls); };
const tagDe = l => (l.match(/^\[([A-Z]+)\]/) || [, ''])[1].toLowerCase();
const fmt = s => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, '0')}`;

function modelo(f) {
  const e = f.estado, jog = f.jogadores || [];
  const idDe = {}; jog.forEach(j => idDe[j.nome] = j.id);
  const ids = e ? (e.personagens || '').split(',').filter(Boolean) : [];
  const porNome = {}; ids.forEach(id => porNome[e[`p.${id}.nome`]] = id);
  const prontos = e ? ((f.prontos || {})['andar-' + e.andar] || []) : [];
  const agiram = e ? (e.agiram || '').split(',').filter(Boolean) : [];
  const lider = jog[0] ? jog[0].nome : null;
  const herois = ['Ana', 'Bruno', 'Carla'].map(nome => {
    const pid = porNome[nome], id = idDe[nome], t = (f.terminais || {})[LETRA[nome]] || {};
    const reserva = Object.keys(f.classes || {}).find(c => f.classes[c] === id);
    const h = {nome, id, presente: !!id, processo: !!t.vivo, lider: lider === nome, emJogo: !!pid,
      classe: CLASSE[pid ? e[`p.${pid}.classe`] : reserva] || ''};
    if (pid) Object.assign(h, {hp: +e[`p.${pid}.hp`], hpMax: +e[`p.${pid}.hpMax`], atk: +e[`p.${pid}.ataque`],
      def: e[`p.${pid}.defendendo`] === 'true', pronto: prontos.includes(pid), agiu: agiram.includes(pid), dono: e['bau.dono'] === pid});
    return h;
  });
  const nomeDe = id => (jog.find(j => j.id === id) || {}).nome || (e && e[`p.${id}.nome`]) || '?';
  return {f, e, herois, lider, nomeDe, fase: e ? e.fase : null, prontos: prontos.length,
    esperados: herois.filter(h => h.emJogo && h.hp > 0 && h.presente).length,
    inimigo: e ? {nome: e['inimigo.nome'], hp: +e['inimigo.hp'], max: +e['inimigo.hpMax'], dano: e['inimigo.dano']} : null,
    bau: e && e['bau.premio'] ? {premio: PREMIO[e['bau.premio']] || e['bau.premio'], dono: e['bau.dono'] ? nomeDe(e['bau.dono']) : null} : null};
}

function desenhaHerois(m) {
  for (const h of m.herois) {
    const el = $('#h-' + h.nome), a = ant && ant.herois.find(x => x.nome === h.nome);
    el.classList.toggle('ausente', !h.presente && !h.emJogo);
    el.classList.toggle('morto', h.emJogo && h.hp <= 0);
    el.classList.toggle('lider', h.lider);
    if (h.lider && !(a && a.lider)) reanima(el.querySelector('.coroa'), 'pop');
    if (el.dataset.classe !== h.classe) { el.dataset.classe = h.classe; el.querySelector('.avatar svg').innerHTML = AVATAR[h.classe]; }
    el.querySelector('.classe').textContent = h.classe || (h.presente ? 'escolhendo classe' : '');
    const bar = el.querySelector('.hp i'), txt = el.querySelector('.hp span');
    if (h.emJogo) { bar.style.width = Math.max(0, 100 * h.hp / h.hpMax) + '%'; txt.textContent = `HP ${h.hp}/${h.hpMax} · ATK ${h.atk}`; }
    else { bar.style.width = '0'; txt.textContent = h.presente ? 'no lobby' : 'fora do lobby'; }
    const tags = [];
    if (h.emJogo && h.hp <= 0) tags.push(['morto', 'morto']);
    if (h.presente && !h.processo) tags.push(['sessão expirando', 'exp']);
    if (!h.presente && h.emJogo) tags.push(['desconectado', 'caiu']);
    if (m.fase === 'PREPARACAO' && h.pronto) tags.push(['pronto', 'pronto']);
    if (m.fase === 'TURNO_JOGADORES' && h.agiu) tags.push(['agiu', 'agiu']);
    if (h.def) tags.push(['defendendo', 'def']);
    if (h.dono) tags.push(['pegou o baú', 'bau']);
    if (h.lider) tags.push(['líder', 'bau']);
    const html = tags.map(([t, c]) => `<span class="tag ${c}">${t}</span>`).join('');
    const box = el.querySelector('.tags'); if (box.innerHTML !== html) box.innerHTML = html;
    if (a && a.emJogo && h.emJogo) {
      if (h.hp < a.hp) { reanima(el, 'treme'); flutua(el, h.hp - a.hp, 'dano'); }
      if (h.hp > a.hp) flutua(el, '+' + (h.hp - a.hp), 'cura');
      if (h.atk > a.atk) flutua(el, `+${h.atk - a.atk} ATK`, 'ouro');
    }
  }
}

function desenhaCentro(m) {
  $('#fase').textContent = m.fase ? FASE[m.fase] : 'Lobby';
  $('#rodada').textContent = m.e ? `Andar ${m.e.andar} · Rodada ${m.e.rodada} · inimigos derrotados: ${m.e.derrotados}` : `${(m.f.jogadores || []).length} no lobby`;
  const lobby = $('#lobby'); lobby.hidden = !!m.e;
  if (!m.e) {
    const html = ['guerreiro', 'mago', 'clerigo'].map(c => {
      const id = (m.f.classes || {})[c], dono = id ? m.nomeDe(id) : null;
      return `<div class="slot ${dono ? 'tomada' : ''}" data-dono="${esc(dono)}"><svg viewBox="0 0 48 48">${AVATAR[CLASSE[c]]}</svg><b>${CLASSE[c]}</b><span></span></div>`;
    });
    const atuais = [...lobby.children].map(s => s.dataset.dono).join(',');
    const novos = ['guerreiro', 'mago', 'clerigo'].map(c => { const id = (m.f.classes || {})[c]; return id ? m.nomeDe(id) : ''; }).join(',');
    if (lobby.children.length !== 3 || atuais !== novos) {
      lobby.innerHTML = html.join('');
      [...lobby.children].forEach(s => s.querySelector('span').textContent = s.dataset.dono || 'livre');
    }
  }
  const bau = $('#bau'), tinha = !bau.hidden;
  bau.hidden = !m.bau;
  if (m.bau) {
    if (!tinha) reanima(bau, 'chega');
    bau.classList.toggle('aberto', !!m.bau.dono);
    $('#bau-txt').textContent = m.bau.dono ? `${m.bau.premio} para ${m.bau.dono}` : `Baú fechado: ${m.bau.premio}`;
  }
  const feed = $('#feed'), e = m.e;
  if (!e) { if (seqVisto) { feed.textContent = ''; seqVisto = 0; } return; }
  const seq = +e['eventos.seq'];
  if (seq < seqVisto) { feed.textContent = ''; seqVisto = 0; }
  for (let s = Math.max(seqVisto + 1, seq - 3); s <= seq; s++) {
    if (e['evento.' + s] === undefined) continue;
    const li = document.createElement('li'); li.textContent = e['evento.' + s]; feed.appendChild(li);
  }
  while (feed.children.length > 4) feed.firstChild.remove();
  seqVisto = seq;
}

function desenhaInimigo(m) {
  const el = $('#inimigo'), i = m.inimigo, a = ant && ant.inimigo;
  const portao = $('#portao'), fim = $('#fim');
  fim.hidden = m.fase !== 'FIM';
  if (!i) {
    el.querySelector('.nome').textContent = 'Inimigo'; el.querySelector('.hp span').textContent = '—';
    $('#ini-info').textContent = 'Aparece quando as três classes forem escolhidas';
    el.classList.remove('caiu'); portao.classList.remove('aberto'); $('#portao-txt').textContent = 'Lobby';
    return;
  }
  el.querySelector('.nome').textContent = i.nome;
  el.querySelector('.hp i').style.width = Math.max(0, 100 * i.hp / i.max) + '%';
  el.querySelector('.hp span').textContent = `HP ${i.hp}/${i.max}`;
  $('#ini-info').textContent = `Ataque ${i.dano} por rodada`;
  el.classList.toggle('caiu', i.hp <= 0);
  if (a && a.nome === i.nome && i.hp < a.hp) { reanima(el, 'treme'); flutua(el, i.hp - a.hp, 'dano'); }
  portao.classList.toggle('aberto', m.fase !== 'PREPARACAO');
  $('#portao-txt').textContent = `Barreira · prontos ${m.prontos}/${m.esperados}`;
  if (m.fase === 'FIM') fim.innerHTML = `<div>Fim de jogo<small>Inimigos derrotados: ${+m.e.derrotados} · rodada ${+m.e.rodada}</small></div>`;
}

function linhasZk(m) {
  const f = m.f, rows = [];
  if (!f.zk) return rows;
  (f.jogadores || []).forEach((j, i) => rows.push({k: 'players/' + j.id, d: j.nome + (i === 0 ? ' · líder' : ''), c: i === 0 ? 'ouro' : ''}));
  Object.entries(f.classes || {}).forEach(([c, id]) => rows.push({k: 'classes/' + c, d: '→ ' + m.nomeDe(id)}));
  (f.locks && f.locks.classes || []).forEach(p => rows.push({k: 'locks/classes/' + p, d: 'pedido de lock', c: 'lock'}));
  if (m.e) rows.push({k: 'state', d: `versão ${f.versao} · ${m.e.fase} · rodada ${m.e.rodada}`, v: f.versao, c: 'ouro'});
  Object.entries(f.prontos || {}).forEach(([a, ids]) => {
    rows.push({k: 'ready/' + a, d: `barreira · ${ids.length} pronto(s)`});
    ids.forEach(id => rows.push({k: `ready/${a}/${id}`, d: m.nomeDe(id)}));
  });
  (f.fila || []).forEach(q => rows.push({k: 'queue/' + q.id, d: `${m.nomeDe(q.acao.jogador)} · ${String(q.acao.acao).toLowerCase()}`, c: 'fila'}));
  (f.locks && f.locks.chest || []).forEach(p => rows.push({k: 'locks/chest/' + p, d: 'pedido de lock', c: 'lock'}));
  return rows;
}

function desenhaZk(m) {
  const box = $('#nos'), rows = linhasZk(m), vivos = new Set(rows.map(r => r.k));
  for (const [k, el] of nosEl) if (!vivos.has(k) && !el.classList.contains('sai')) {
    el.classList.add('sai');
    setTimeout(() => { el.remove(); if (nosEl.get(k) === el) nosEl.delete(k); }, 700);
  }
  let depois = null;
  for (let i = rows.length - 1; i >= 0; i--) {
    const r = rows[i];
    let el = nosEl.get(r.k);
    if (el && el.classList.contains('sai')) { el.remove(); el = null; }
    if (!el) {
      el = document.createElement('div'); el.className = 'no novo ' + (r.c || '');
      el.innerHTML = '<code></code><span></span>'; el.querySelector('code').textContent = '/' + r.k;
      box.insertBefore(el, depois); nosEl.set(r.k, el);
    }
    el.querySelector('span').textContent = r.d;
    if (r.v !== undefined && el.dataset.v !== String(r.v)) { if (el.dataset.v) reanima(el, 'pisca'); el.dataset.v = r.v; }
    depois = el;
  }
}

function linhaTerm(p, txt, cls) {
  const t = T[p]; if (!t) return;
  const s = document.createElement('span'); s.className = 'l ' + (cls || ''); s.textContent = txt;
  t.el.appendChild(s);
  while (t.el.childNodes.length > 500) t.el.firstChild.remove();
  t.el.scrollTop = t.el.scrollHeight;
}

function novoPedido(p, cmd) {
  const [verbo, ...resto] = cmd.split(' '), arg = resto.join(' '), quem = NOMES[p];
  const card = $('#h-' + quem);
  if (card) { const b = document.createElement('span'); b.className = 'bolha'; b.textContent = cmd; card.appendChild(b); setTimeout(() => b.remove(), 1800); }
  if (verbo === 'escolher' || verbo === 'abrir') {
    const li = document.createElement('li'); li.className = 'pedido aguardando';
    li.innerHTML = '<i class="cad"></i><span></span><em>aguardando o lock…</em>';
    li.querySelector('span').textContent = verbo === 'abrir' ? `${quem} pede o lock do baú` : `${quem} pede o lock de classe: ${arg}`;
    const ul = $('#pedidos'); ul.appendChild(li); while (ul.children.length > 4) ul.firstChild.remove();
    pend[p].push({tipo: verbo, li});
  }
  if (['atacar', 'defender', 'curar'].includes(verbo)) {
    const it = document.createElement('div'); it.className = 'item';
    it.innerHTML = '<b></b><span></span><small>enviando…</small>';
    it.querySelector('b').textContent = quem; it.querySelector('span').textContent = cmd;
    $('#trilho').appendChild(it);
    setTimeout(() => { if (it.isConnected && !it.classList.contains('processada')) { it.classList.add('perdida'); it.querySelector('small').textContent = 'sem resposta'; } }, 30000);
    pend[p].push({tipo: 'acao', it});
  }
}

function resolve(p, tipo, txt, venceu) {
  const lista = pend[p], i = lista.findIndex(x => x.tipo === tipo);
  if (i < 0) return;
  const {li} = lista.splice(i, 1)[0];
  li.classList.remove('aguardando'); li.classList.add(venceu ? 'ganhou' : 'perdeu');
  li.querySelector('em').textContent = txt;
}

function resposta(p, linha) {
  let m;
  if ((m = linha.match(/^\[CLASSE\] (.*)$/))) resolve(p, 'escolher', m[1], /Você escolheu/.test(linha));
  else if ((m = linha.match(/^\[LOCK\] (Você abriu.*|O baú já foi aberto.*|Não há baú.*|Só personagens.*)$/))) resolve(p, 'abrir', m[1], /Você abriu/.test(linha));
  else if (/^\[QUEUE\] (Ação enviada|Ainda não há partida)/.test(linha)) {
    const x = pend[p].find(y => y.tipo === 'acao' && !y.enviada);
    if (x) { x.enviada = true; x.it.querySelector('small').textContent = 'em /queue'; }
  } else if ((m = linha.match(/^\[QUEUE\] Processada (acao-\d+) \((.+?)\)/))) {
    const q = LETRA[m[2]], lista = pend[q] || [], i = lista.findIndex(y => y.tipo === 'acao');
    const num = m[1].replace(/acao-0*/, 'acao-');
    consumidas.push(`${num} ${m[2]}`); if (consumidas.length > 8) consumidas.shift();
    $('#ordem').textContent = 'Consumidas pelo líder, em ordem: ' + consumidas.join(' → ');
    if (i < 0) return;
    const {it} = lista.splice(i, 1)[0];
    it.querySelector('small').textContent = num; it.classList.add('processada');
    setTimeout(() => { it.classList.add('consumida'); setTimeout(() => it.remove(), 700); }, 900);
  }
}

function limpaJogo() {
  for (const p of ['A', 'B', 'C']) { T[p].el.textContent = ''; pend[p] = []; }
  $('#trilho').querySelectorAll('.item').forEach(x => x.remove());
  $('#pedidos').textContent = ''; $('#ordem').textContent = ''; consumidas.length = 0;
}

function li(cls, txt) { const e = document.createElement('li'); e.className = cls; e.textContent = txt; return e; }

function trata(ev) {
  const passos = $('#passos');
  const atual = () => passos.querySelectorAll('.cena.atual').forEach(x => x.classList.remove('atual'));
  switch (ev.tipo) {
    case 'inicio': passos.textContent = ''; ok = falhas = 0; inicio = ev.t; fimEv = null; cenaUl = null; limpaJogo(); break;
    case 'jogo': passos.appendChild(li('jogo px', ev.texto)); cenaUl = null; limpaJogo(); break;
    case 'cena': { atual(); const e = li('cena atual', ev.texto); cenaUl = document.createElement('ul'); e.appendChild(cenaUl); passos.appendChild(e); break; }
    case 'check': (cenaUl || passos).appendChild(li('check ' + (ev.ok === 'sim' ? 'ok' : 'nao'), ev.texto)); ev.ok === 'sim' ? ok++ : falhas++; break;
    case 'nota': (cenaUl || passos).appendChild(li('nota', ev.texto)); break;
    case 'comando': linhaTerm(ev.quem, ev.texto, 'cmd'); novoPedido(ev.quem, ev.texto); break;
    case 'processo':
      if (ev.texto === 'kill -9') {
        linhaTerm(ev.quem, '✕ kill -9 neste processo', 'sis'); reanima($('#t' + ev.quem), 'abate'); reanima($('#h-' + NOMES[ev.quem]), 'abatido');
      } else linhaTerm(ev.quem, '— processo iniciado —', 'sis');
      break;
    case 'fim': fimEv = ev; atual(); passos.appendChild(li('fim px ' + (ev.ok === 'sim' ? 'ok' : 'nao'), ev.texto)); break;
  }
  $('#painel').scrollTop = $('#painel').scrollHeight;
}

function desenhaTerminais(f) {
  for (const p of ['A', 'B', 'C']) {
    const d = (f.terminais || {})[p], t = T[p];
    if (!d) continue;
    if (d.pid !== t.pid) { t.pid = d.pid; t.n = 0; }
    if (d.linhas.length < t.n) t.n = 0;
    for (; t.n < d.linhas.length; t.n++) { const l = d.linhas[t.n]; linhaTerm(p, l, 't-' + tagDe(l)); resposta(p, l); }
    const box = $('#t' + p); box.classList.toggle('vivo', d.vivo);
    box.querySelector('.st').textContent = d.vivo ? 'processo ativo' : d.pid ? 'processo encerrado' : 'sem processo';
  }
}

function desenhaTopo(f) {
  $('#ok').textContent = ok; $('#falhas').textContent = falhas;
  const st = $('#status');
  st.textContent = f.rodando ? 'Rodando' : fimEv ? (falhas ? 'Concluído com falhas' : 'Concluído') : 'Parado';
  st.className = 'pill ' + (f.rodando ? 'rodando' : fimEv ? (falhas ? 'nao' : 'ok') : '');
  const bt = $('#iniciar'); bt.hidden = f.rodando; bt.textContent = fimEv ? 'Rodar de novo' : 'Iniciar teste';
  $('#tempo').textContent = inicio ? fmt(((fimEv ? fimEv.t : f.agora) - inicio) / 1000) : '0:00';
  $('#consumidor').textContent = f.jogadores && f.jogadores[0] ? 'líder: ' + f.jogadores[0].nome : 'sem líder';
  $('#fila-vazia').hidden = $('#trilho').querySelectorAll('.item').length > 0;
}

function aplicar(f) {
  const r = f.roteiro || [];
  if (r.length < ri) ri = 0;
  for (; ri < r.length; ri++) trata(r[ri]);
  const m = modelo(f);
  desenhaHerois(m); desenhaCentro(m); desenhaInimigo(m); desenhaZk(m); desenhaTerminais(f); desenhaTopo(f);
  $('#conexao').textContent = f.zk ? '' : 'ZooKeeper indisponível';
  ant = m;
}

let ocupado = false;
async function tique() {
  if (ocupado) return;
  ocupado = true;
  try {
    const resp = await fetch('/estado', {cache: 'no-store'});
    aplicar(await resp.json());
  } catch (err) {
    $('#conexao').textContent = 'Sem contato com o observador';
  } finally { ocupado = false; }
}
$('#iniciar').addEventListener('click', () => fetch('/iniciar', {method: 'POST', headers: {'X-Teste-Ao-Vivo': '1'}}).catch(() => {}));
setInterval(tique, 250);
tique();
}
