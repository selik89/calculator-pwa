(() => {
  'use strict';

  const HISTORY_KEY = 'calcHistory.pwa.entries.v1';
  const $ = id => document.getElementById(id);
  const expressionNode = $('expression');
  const resultNode = $('result');
  const historySheet = $('historySheet');
  const historyBackdrop = $('historyBackdrop');
  const historyGroups = $('historyGroups');
  const emptyHistory = $('emptyHistory');
  const toastNode = $('toast');

  let expression = '0';
  let resultText = '0';
  let isShowingFinalResult = false;
  let lastResultValue = null;
  let entries = loadHistory();
  let toastTimeout = null;
  let dragStartY = null;

  function loadHistory() {
    try {
      const raw = localStorage.getItem(HISTORY_KEY);
      const parsed = raw ? JSON.parse(raw) : [];
      return Array.isArray(parsed) ? parsed.filter(item => item && typeof item.expression === 'string' && typeof item.result === 'string' && item.date) : [];
    } catch (error) {
      console.warn('Не удалось прочитать историю:', error);
      return [];
    }
  }
  function saveHistory(announce = false) {
    try {
      const serialized = JSON.stringify(entries);
      localStorage.setItem(HISTORY_KEY, serialized);
      const check = localStorage.getItem(HISTORY_KEY);
      if (check !== serialized) throw new Error('Запись в память браузера не подтвердилась.');
      if (announce) showToast('Расчёт сохранён в историю');
      return true;
    } catch (error) {
      console.error('Ошибка сохранения истории:', error);
      showToast('Не удалось сохранить историю: ' + (error && error.message ? error.message : 'ошибка памяти браузера'));
      return false;
    }
  }
  function formatNumber(value) {
    if (!Number.isFinite(value)) throw new Error('Слишком большое или неопределённое значение.');
    const clean = Math.abs(value) < 1e-10 ? 0 : value;
    return new Intl.NumberFormat('ru-RU', { useGrouping: false, maximumFractionDigits: 10, minimumFractionDigits: 0 }).format(clean);
  }

  class ExpressionParser {
    constructor(input) {
      this.chars = Array.from(input.replaceAll('×', '*').replaceAll('÷', '/').replaceAll('−', '-').replaceAll(',', '.'));
      this.index = 0;
    }
    parse() {
      const value = this.parseExpression();
      this.skipSpaces();
      if (this.index !== this.chars.length) throw new Error('Проверь выражение и попробуй ещё раз.');
      if (!Number.isFinite(value)) throw new Error('Слишком большое или неопределённое значение.');
      return Math.abs(value) < 1e-10 ? 0 : value;
    }
    parseExpression() {
      let value = this.parseTerm();
      while (true) {
        this.skipSpaces();
        if (this.consume('+')) value += this.parseTerm();
        else if (this.consume('-')) value -= this.parseTerm();
        else return value;
      }
    }
    parseTerm() {
      let value = this.parseUnary();
      while (true) {
        this.skipSpaces();
        if (this.consume('*')) value *= this.parseUnary();
        else if (this.consume('/')) {
          const divisor = this.parseUnary();
          if (divisor === 0) throw new Error('На ноль делить нельзя.');
          value /= divisor;
        } else return value;
      }
    }
    parseUnary() {
      this.skipSpaces();
      if (this.consume('+')) return this.parseUnary();
      if (this.consume('-')) return -this.parseUnary();
      return this.parsePostfix();
    }
    parsePostfix() {
      let value = this.parsePrimary();
      this.skipSpaces();
      while (this.consume('%')) { value /= 100; this.skipSpaces(); }
      return value;
    }
    parsePrimary() {
      this.skipSpaces();
      if (this.consume('(')) {
        const value = this.parseExpression();
        this.skipSpaces();
        if (!this.consume(')')) throw new Error('Проверь выражение и попробуй ещё раз.');
        return value;
      }
      const start = this.index;
      let number = '', hasDigit = false, hasDecimal = false;
      while (this.index < this.chars.length) {
        const ch = this.chars[this.index];
        if (ch >= '0' && ch <= '9') { number += ch; hasDigit = true; this.index++; }
        else if (ch === '.' && !hasDecimal) { number += ch; hasDecimal = true; this.index++; }
        else break;
      }
      if (!hasDigit || this.index <= start) throw new Error('Проверь выражение и попробуй ещё раз.');
      const value = Number(number);
      if (!Number.isFinite(value)) throw new Error('Слишком большое или неопределённое значение.');
      return value;
    }
    consume(character) {
      if (this.index < this.chars.length && this.chars[this.index] === character) { this.index++; return true; }
      return false;
    }
    skipSpaces() { while (this.index < this.chars.length && /\s/.test(this.chars[this.index])) this.index++; }
  }

  const evaluate = source => new ExpressionParser(source).parse();
  const isDigit = character => !!character && character >= '0' && character <= '9';
  const isOperator = character => ['+', '−', '×', '÷'].includes(character);
  function prepareForEditing(startNew) {
    if (!isShowingFinalResult) return;
    expression = startNew ? '0' : formatNumber(lastResultValue ?? Number(resultText.replace(',', '.')));
    isShowingFinalResult = false;
  }
  function updateDisplay() {
    expressionNode.textContent = expression;
    expressionNode.setAttribute('aria-label', `Выражение: ${expression}`);
    try {
      const display = isShowingFinalResult ? resultText : formatNumber(evaluate(expression));
      resultNode.textContent = display;
      resultNode.setAttribute('aria-label', `Результат: ${display}`);
    } catch (_) { resultNode.textContent = isShowingFinalResult ? resultText : '0'; }
    expressionNode.style.fontSize = expression.length > 24 ? 'clamp(20px, 4.4vw, 27px)' : '';
  }
  function inputDigit(digit) {
    if (!/^\d$/.test(digit)) return;
    prepareForEditing(true);
    if (expression === '0' || expression === '') expression = digit;
    else if (expression.endsWith('%')) expression += '×' + digit;
    else expression += digit;
    updateDisplay();
  }
  function inputDecimal() {
    prepareForEditing(true);
    if (!expression) expression = '0,';
    else if (expression.endsWith('%')) expression += '×0,';
    else if (isOperator(expression.at(-1))) expression += '0,';
    else {
      const currentNumber = expression.split(/[+−×÷]/).at(-1) || '';
      if (currentNumber.includes(',')) return;
      expression = expression === '0' ? '0,' : expression + ',';
    }
    updateDisplay();
  }
  function inputOperator(symbol) {
    if (!['+', '−', '×', '÷'].includes(symbol)) return;
    prepareForEditing(false);
    if (expression === '0') { if (symbol === '−') expression = '−'; updateDisplay(); return; }
    if (!expression) return;
    if (expression.endsWith(',')) expression += '0';
    const last = expression.at(-1);
    if (isOperator(last)) {
      if (symbol === '−' && last !== '−') expression += symbol;
      else if (expression.length === 1 && last === '−') return;
      else expression = expression.slice(0, -1) + symbol;
    } else if (isDigit(last) || last === '%') expression += symbol;
    updateDisplay();
  }
  function inputPercent() {
    prepareForEditing(false);
    const last = expression.at(-1);
    if (!last || last === '%' || isOperator(last)) return;
    if (last === ',') expression += '0%';
    else if (isDigit(last)) expression += '%';
    updateDisplay();
  }
  function toggleSign() {
    prepareForEditing(false);
    const chars = Array.from(expression);
    let end = chars.length;
    if (chars.at(-1) === '%') end--;
    let start = end;
    while (start > 0 && (isDigit(chars[start - 1]) || chars[start - 1] === ',')) start--;
    if (start >= end) return;
    if (start > 0 && chars[start - 1] === '−') {
      const signIndex = start - 1;
      const before = signIndex > 0 ? chars[signIndex - 1] : null;
      if (before === null || isOperator(before)) chars.splice(signIndex, 1);
      else chars.splice(start, 0, '−');
    } else chars.splice(start, 0, '−');
    expression = chars.join('');
    updateDisplay();
  }
  function deleteLast() {
    if (isShowingFinalResult) {
      expression = formatNumber(lastResultValue ?? Number(resultText.replace(',', '.')));
      isShowingFinalResult = false;
    }
    expression = Array.from(expression).slice(0, -1).join('');
    if (!expression || expression === '−') expression = '0';
    updateDisplay();
  }
  function clearCalculator() {
    expression = '0'; resultText = '0'; lastResultValue = null; isShowingFinalResult = false; updateDisplay();
  }
  function createHistoryId() {
    try {
      const cryptoAPI = window.crypto;
      if (cryptoAPI && typeof cryptoAPI.randomUUID === 'function') {
        return cryptoAPI.randomUUID();
      }
    } catch (_) {
      // В старых WebKit используем запасной идентификатор.
    }
    return `${Date.now()}-${Math.random().toString(16).slice(2)}`;
  }

  function calculate() {
    try {
      const sourceExpression = expression;
      const value = evaluate(sourceExpression);
      const formattedResult = formatNumber(value);

      // Сначала показываем результат. Сохранение истории не должно мешать вычислению.
      resultText = formattedResult;
      lastResultValue = value;
      isShowingFinalResult = true;
      updateDisplay();

      entries.unshift({
        id: createHistoryId(),
        expression: sourceExpression,
        result: formattedResult,
        date: new Date().toISOString()
      });
      saveHistory(true);
      if (!historySheet.hidden) renderHistory();
    } catch (error) {
      showToast(error && error.message ? error.message : 'Не удалось выполнить расчёт.');
    }
  }
  function handleKey(key) {
    switch (key) {
      case 'AC': clearCalculator(); break;
      case '⌫': deleteLast(); break;
      case '%': inputPercent(); break;
      case '±': toggleSign(); break;
      case '=': calculate(); break;
      case ',': inputDecimal(); break;
      case '+': case '−': case '×': case '÷': inputOperator(key); break;
      default: inputDigit(key);
    }
  }
  function localDayKey(date) {
    return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`;
  }
  function formatDayTitle(date) {
    const today = new Date();
    const yesterday = new Date(); yesterday.setDate(today.getDate() - 1);
    if (localDayKey(date) === localDayKey(today)) return 'Сегодня';
    if (localDayKey(date) === localDayKey(yesterday)) return 'Вчера';
    return new Intl.DateTimeFormat('ru-RU', { day: 'numeric', month: 'long', year: 'numeric' }).format(date);
  }
  const formatTime = date => new Intl.DateTimeFormat('ru-RU', { hour: '2-digit', minute: '2-digit' }).format(date);

  function renderHistory() {
    historyGroups.replaceChildren();
    emptyHistory.hidden = entries.length > 0;
    if (!entries.length) return;
    const groups = new Map();
    for (const entry of entries) {
      const date = new Date(entry.date), key = localDayKey(date);
      if (!groups.has(key)) groups.set(key, { date, entries: [] });
      groups.get(key).entries.push(entry);
    }
    const sorted = Array.from(groups.values()).sort((a, b) => b.date - a.date);
    for (const group of sorted) {
      const heading = document.createElement('h2');
      heading.className = 'history-day';
      heading.textContent = formatDayTitle(group.date);
      historyGroups.append(heading);
      for (const entry of group.entries.sort((a, b) => new Date(b.date) - new Date(a.date))) {
        const row = document.createElement('article');
        row.className = 'history-entry';
        const select = document.createElement('button');
        select.className = 'entry-select'; select.type = 'button';
        const expr = document.createElement('span'); expr.className = 'entry-expression'; expr.textContent = entry.expression;
        const bottom = document.createElement('span'); bottom.className = 'entry-bottom';
        const value = document.createElement('strong'); value.className = 'entry-result'; value.textContent = entry.result;
        const time = document.createElement('time'); time.className = 'entry-time'; time.textContent = formatTime(new Date(entry.date));
        bottom.append(value, time); select.append(expr, bottom);
        select.addEventListener('click', () => {
          expression = entry.result; resultText = entry.result;
          lastResultValue = Number(entry.result.replace(',', '.'));
          isShowingFinalResult = true; updateDisplay(); closeHistory();
        });
        const remove = document.createElement('button');
        remove.className = 'entry-delete'; remove.type = 'button';
        remove.setAttribute('aria-label', 'Удалить вычисление');
        remove.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 7h16M10 11v6m4-6v6M6 7l1 14h10l1-14M9 7V4h6v3"></path></svg>';
        remove.addEventListener('click', () => { entries = entries.filter(item => item.id !== entry.id); saveHistory(); renderHistory(); });
        row.append(select, remove); historyGroups.append(row);
      }
    }
  }
  function openHistory() {
    renderHistory(); historySheet.hidden = false; historyBackdrop.hidden = false;
    historySheet.classList.remove('expanded'); document.body.classList.add('history-is-open');
    $('historyClose').focus({ preventScroll: true });
  }
  function closeHistory() {
    historySheet.hidden = true; historyBackdrop.hidden = true;
    historySheet.classList.remove('expanded'); document.body.classList.remove('history-is-open');
    $('historyOpen').focus({ preventScroll: true });
  }
  const toggleExpanded = () => historySheet.classList.toggle('expanded');
  function showToast(message) {
    toastNode.textContent = message; toastNode.classList.add('visible');
    clearTimeout(toastTimeout);
    toastTimeout = setTimeout(() => toastNode.classList.remove('visible'), 2600);
  }

  // Кнопка равенства имеет свой обработчик, чтобы на iOS запускать расчёт напрямую.
  document.querySelectorAll('[data-key]').forEach(button => {
    if (button.dataset.key === '=') return;
    button.type = 'button';
    button.addEventListener('click', event => {
      event.preventDefault();
      handleKey(button.dataset.key);
    });
  });
  const equalsButton = document.querySelector('.key.equals[data-key="="]');
  if (equalsButton) {
    equalsButton.type = 'button';
    equalsButton.addEventListener('click', event => {
      event.preventDefault();
      calculate();
    });
  }
  $('historyOpen').addEventListener('click', openHistory);
  $('historyClose').addEventListener('click', closeHistory);
  historyBackdrop.addEventListener('click', closeHistory);
  $('sheetHandle').addEventListener('click', toggleExpanded);
  $('clearHistory').addEventListener('click', () => {
    if (!entries.length) return;
    if (window.confirm('Удалить всю историю расчётов? Это действие нельзя отменить.')) { entries = []; saveHistory(); renderHistory(); }
  });
  $('sheetHandle').addEventListener('pointerdown', event => { dragStartY = event.clientY; });
  $('sheetHandle').addEventListener('pointerup', event => {
    if (dragStartY === null) return;
    const delta = event.clientY - dragStartY; dragStartY = null;
    if (delta < -35) historySheet.classList.add('expanded');
    else if (delta > 35) { if (historySheet.classList.contains('expanded')) historySheet.classList.remove('expanded'); else closeHistory(); }
  });
  document.addEventListener('keydown', event => {
    if (event.key === 'Escape' && !historySheet.hidden) closeHistory();
    if (!historySheet.hidden) return;
    if (/^\d$/.test(event.key)) handleKey(event.key);
    else if (event.key === '.' || event.key === ',') handleKey(',');
    else if (['+', '-', '*', '/'].includes(event.key)) {
      event.preventDefault();
      handleKey(({ '+': '+', '-': '−', '*': '×', '/': '÷' })[event.key]);
    } else if (event.key === 'Enter' || event.key === '=') { event.preventDefault(); handleKey('='); }
    else if (event.key === 'Backspace') handleKey('⌫');
    else if (event.key === 'Escape') handleKey('AC');
    else if (event.key === '%') handleKey('%');
  });

  updateDisplay(); renderHistory();
  if ('serviceWorker' in navigator && (location.protocol === 'https:' || location.hostname === 'localhost')) {
    window.addEventListener('load', () => navigator.serviceWorker.register('./service-worker.js', { scope: './' })
      .catch(error => console.warn('Service Worker не зарегистрирован:', error)));
  }
})();