'use strict';

const { pages, paths } = window.TCN_DESIGN;
const setupPage = pages.length - 1;
const stage = document.querySelector('#stage');
const device = document.querySelector('#device');
const viewport = document.querySelector('#viewport');
const profiles = document.querySelector('#profile');
const screens = document.querySelector('#screen');
const back = document.querySelector('#back');
const fullscreen = document.querySelector('#fullscreen');
const message = document.querySelector('#message');
const svgNamespace = 'http://www.w3.org/2000/svg';
const pageStates = pages.map(() => ({ fields: {}, choices: {}, prices: {}, filled: {}, events: [] }));
const setupSteps = Object.keys(pages[setupPage].screens);
const mainRoutes = {
  'Doanh thu và hộp tiền': 'G1', 'Hàng hóa và giá': 'G2', 'Phần cứng': 'G3',
  'Kết nối và thanh toán': 'G4', 'Bảo mật và quản trị': 'G5', 'Hệ thống': 'G6',
};
const detailRoutes = {
  'Thông tin doanh thu': '01', 'Xóa hộp tiền': '07', 'Thông tin sản phẩm': '02',
  'Cài giá sản phẩm': '03', 'Mở khóa động cơ': '04', 'Kiểm tra động cơ': '05',
  'Bộ điều khiển': '25', 'Thanh toán Visa': '16', 'Cài kết nối mạng': '17',
  'Cài đặt thời gian': '18', 'Thay đổi mật khẩu': '21', 'Sao lưu cấu hình': '29',
  'Admin · Xóa dữ liệu': '23', 'Cập nhật phần mềm': '22', 'Quảng cáo và hình ảnh': '24',
  'Hỗ trợ từ xa': '30', 'Tự kiểm tra máy': '28', 'Nhật ký máy': '27', 'Thoát ứng dụng': '26',
};
const parentRoutes = {
  '01': 'G1', '07': 'G1', '07B': '07', '02': 'G2', '02B': '02', '03': 'G2',
  '04': 'G3', '05': 'G3', '25': 'G3', '16': 'G4', '17': 'G4', '18': 'G4',
  '21': 'G5', '29': 'G5', '23': 'G5', '22': 'G6', '24': 'G6', '24B': '24',
  '30': 'G6', '28': 'G6', '27': 'G6', '26': 'G6',
};
const dropdownOptions = {
  'Cấp địa chỉ IP': ['Tự động (DHCP)', 'Tĩnh'],
  'Chọn loại bo mạch': ['TCN mạch đỏ', 'TCN mạch xanh'],
  'Đầu đọc thẻ': ['Sẵn sàng', 'Tắt'],
  'Múi giờ của máy': ['Asia/Ho_Chi_Minh', 'UTC'],
  'Múi giờ': ['Việt Nam (UTC+07:00)', 'UTC'],
};
const inputLabels = new Set([
  'Giá bán mới (₫)', 'Mã thiết bị thanh toán', 'Địa chỉ máy chủ', 'Địa chỉ IPv4',
  'Điều chỉnh đồng hồ (phút)', 'Mật khẩu hiện tại', 'Mật khẩu mới', 'Nhập lại mật khẩu mới',
  'Xác nhận mã máy', 'Phiên bản cần cài', 'Đường dẫn ảnh quảng cáo', 'Mật khẩu kỹ thuật',
  'Nhập lại mật khẩu', 'Tên máy', 'Mã máy', 'Địa điểm', 'Model', 'Số serial',
  'Người phụ trách', 'Số tầng', 'Số ô mỗi tầng',
]);
const workButtons = new Set([
  'Lưu giá', 'Làm đầy hàng', 'Xác nhận đặt về 0 ₫', 'Mở khóa động cơ', 'Kiểm tra động cơ',
  'Chạy tự kiểm tra', 'Lưu cấu hình bo mạch', 'Lưu thanh toán', 'Kiểm tra kết nối',
  'Lưu kết nối mạng', 'Lưu thời gian', 'Đổi mật khẩu', 'Tạo bản sao cấu hình',
  'Xóa dữ liệu vận hành', 'Cập nhật phần mềm', 'Lưu ảnh quảng cáo', 'Mở phiên hỗ trợ',
  'Xóa dữ liệu qua hỗ trợ', 'Thoát ứng dụng', 'Tự kiểm tra', 'Hoàn tất lắp đặt',
]);
const checkoutLabels = ['Chọn một sản phẩm để tiếp tục', 'Tiếp tục mua hàng'];

let selectedProfile = 0;
let selectedScreen = '00';
let machineProfile = 0;
let selectedSlot = 'A01';
let search = 'giá';
let searchPanel;
let selectedProduct;

function navigate(profile, screen, replace = false) {
  if (!pages[profile]?.screens[screen]) return;
  const fragment = new URLSearchParams({ may: profile + 1, man: screen }).toString();
  if (location.hash.slice(1) !== fragment) {
    const depth = history.state?.tcnDepth ?? 0;
    history[replace ? 'replaceState' : 'pushState'](
      { tcnDepth: replace ? depth : depth + 1 }, '', '#' + fragment
    );
  }
  showScreen(profile, screen);
}

function readRoute() {
  const route = new URLSearchParams(location.hash.slice(1));
  const profile = Number(route.get('may')) - 1;
  const screen = route.get('man');
  if (pages[profile]?.screens[screen]) showScreen(profile, screen);
  else navigate(0, '00', true);
}

function go(screen) {
  navigate(selectedProfile, screen);
}

function goBack(replace = false) {
  if (selectedProfile === setupPage) {
    const step = setupSteps.indexOf(selectedScreen);
    if (step > 0) navigate(setupPage, setupSteps[step - 1], replace);
    else navigate(machineProfile, '00', replace);
    return;
  }
  navigate(selectedProfile, parentRoutes[selectedScreen] ?? '00', replace);
}

function returnToPreviousScreen() {
  if (history.state?.tcnDepth > 0) history.back();
  else goBack(true);
}

function fitStage() {
  const expanded = document.fullscreenElement === device;
  const viewHeight = window.visualViewport?.height ?? window.innerHeight;
  const availableHeight = expanded ? viewHeight : viewHeight - viewport.getBoundingClientRect().top
    - 2 * parseFloat(getComputedStyle(viewport).paddingTop);
  const scale = Math.min(viewport.clientWidth / 720, Math.max(availableHeight, 360) / 1280);
  device.style.width = expanded ? '100%' : scale * 720 + 'px';
  device.style.height = expanded ? '100%' : scale * 1280 + 'px';
  device.style.setProperty('--scale', scale);
  device.style.setProperty('--stage-left', (device.clientWidth - scale * 720) / 2 + 'px');
  device.style.setProperty('--stage-top', (device.clientHeight - scale * 1280) / 2 + 'px');
}

function labels(layer) {
  return layer.children?.filter(child => child.text !== undefined) ?? [];
}

function fieldKey(name) {
  return selectedScreen + '/' + name;
}

function showScreen(profile, key) {
  if (profile !== selectedProfile || key !== selectedScreen) {
    selectedProduct = undefined;
  }
  selectedProfile = profile;
  selectedScreen = key;
  if (profile !== setupPage) machineProfile = profile;
  const page = pages[profile];
  const screen = page.screens[key];
  const entries = Object.entries(page.screens).sort(([, a], [, b]) => a.title.localeCompare(b.title, 'vi'));
  profiles.value = String(profile);
  screens.replaceChildren(...entries.map(([id, entry]) => new Option(entry.title, id)));
  screens.value = key;
  back.disabled = !(history.state?.tcnDepth > 0 || key !== '00');
  document.title = screen.title + ' | TCN';
  stage.setAttribute('aria-label', screen.title);
  stage.replaceChildren();
  searchPanel = null;
  for (const layer of screen.layers) {
    if (key === 'BH' && layer.text === 'Máy bán hàng') {
      const button = page.screens.G1.layers.find(item => item.name === 'Quay lại');
      const headerBack = renderLayer({ ...button, box: [36, 44, 53, 53] });
      addHit(headerBack, 'Quay lại', returnToPreviousScreen);
      stage.append(headerBack, renderLayer({ ...layer, box: [105, 38, 442, 64] }));
    } else {
      stage.append(renderLayer(layer, true));
    }
  }
  if (key === 'TK') updateSearch();
  fitStage();
}

function renderLayer(layer, topLevel = false) {
  if (layer.path !== undefined) return renderVector(layer);
  const element = document.createElement('div');
  element.className = 'layer';
  const [x, y, width, height] = layer.box;
  Object.assign(element.style, {
    left: x + 'px', top: y + 'px', width: width + 'px', height: height + 'px',
    opacity: layer.opacity ?? 1,
  });
  if (layer.matrix) element.style.transform = 'matrix(' + [...layer.matrix, 0, 0].join(',') + ')';
  if (layer.radius) element.style.borderRadius = typeof layer.radius === 'number' ? layer.radius + 'px' : layer.radius;
  if (layer.clip) element.style.overflow = 'hidden';
  if (layer.stroke) element.style.boxShadow = 'inset 0 0 0 ' + layer.stroke[1] + 'px ' + layer.stroke[0];
  if (layer.font) {
    const [size, weight, lineHeight, horizontal, vertical] = layer.font;
    element.classList.add('label');
    Object.assign(element.style, {
      color: layer.fill, fontSize: size + 'px', fontWeight: weight,
      lineHeight: lineHeight + 'px', textAlign: horizontal,
      justifyContent: { center: 'center', top: 'flex-start', bottom: 'flex-end' }[vertical],
    });
    element.textContent = layer.text;
    return element;
  }
  if (layer.fill) element.style.backgroundColor = layer.fill;
  for (const child of layer.children ?? []) element.append(renderLayer(child));
  if (topLevel && layer.children) wireLayer(layer, element);
  return element;
}

function renderVector(layer) {
  const svg = document.createElementNS(svgNamespace, 'svg');
  const [x, y, width, height] = layer.box;
  svg.classList.add('layer', 'vector');
  svg.setAttribute('aria-hidden', 'true');
  svg.setAttribute('width', Math.max(1, width));
  svg.setAttribute('height', Math.max(1, height));
  svg.style.left = x + 'px';
  svg.style.top = y + 'px';
  if (layer.matrix) svg.style.transform = 'matrix(' + [...layer.matrix, 0, 0].join(',') + ')';
  const path = document.createElementNS(svgNamespace, 'path');
  path.setAttribute('d', paths[layer.path]);
  path.setAttribute('fill', layer.fill ?? 'none');
  if (layer.stroke) {
    path.setAttribute('stroke', layer.stroke[0]);
    path.setAttribute('stroke-width', layer.stroke[1]);
    path.setAttribute('stroke-linecap', 'round');
    path.setAttribute('stroke-linejoin', 'round');
  }
  svg.append(path);
  return svg;
}

function addHit(element, label, action, pressed) {
  const button = document.createElement('button');
  button.type = 'button';
  button.className = 'hit';
  button.setAttribute('aria-label', label);
  if (pressed !== undefined) button.setAttribute('aria-pressed', String(pressed));
  button.addEventListener('click', action);
  element.append(button);
  return button;
}

function addField(layer, element, onInput) {
  const { name } = layer;
  const label = labels(layer)[0]?.text ?? '';
  const state = pageStates[selectedProfile];
  const key = fieldKey(name);
  const field = document.createElement('input');
  field.className = name === 'Tìm kiếm' ? 'field with-icon' : 'field';
  field.setAttribute('aria-label', name === 'Tìm kiếm' ? 'Tìm theo số hoặc tên mục' : name);
  field.setAttribute('autocomplete', 'off');
  const font = labels(layer)[0]?.font;
  if (font) {
    field.style.fontSize = font[0] + 'px';
    field.style.fontWeight = font[1];
  }
  const isPassword = name.toLowerCase().includes('mật khẩu');
  const placeholder = /^(Nhập|Do mạng cấp)/.test(label);
  field.type = isPassword ? 'password' : 'text';
  if (isPassword || /^(Giá bán|Số tầng|Số ô|Điều chỉnh)/.test(name)) field.inputMode = 'numeric';
  field.placeholder = placeholder || name === 'Tìm kiếm' ? label : '';
  field.value = isPassword ? '' : (state.fields[key] ?? (placeholder ? '' : label));
  if (name === 'Tìm kiếm') field.value = selectedScreen === 'TK' ? search : '';
  for (const child of element.querySelectorAll('.label')) child.hidden = true;
  field.addEventListener('input', () => {
    if (!isPassword) state.fields[key] = field.value;
    onInput?.(field.value);
  });
  element.append(field);
}

function notify(title, body, record = false) {
  document.querySelector('#message-title').textContent = title;
  document.querySelector('#message-body').textContent = body;
  if (record) pageStates[selectedProfile].events.unshift(title);
  if (!message.open) message.showModal();
}

function normalize(text) {
  return text.toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/đ/g, 'd');
}

function updateSearch() {
  searchPanel?.remove();
  searchPanel = document.createElement('div');
  searchPanel.className = 'search-results';
  const query = normalize(search.trim());
  const matches = Object.entries(detailRoutes).filter(([name, key]) => normalize(name).includes(query) || key.includes(query));
  for (const [name, key] of matches) {
    const group = pages[selectedProfile].screens[parentRoutes[key]];
    const row = group?.layers.find(layer => layer.name === name);
    if (query === 'gia' && key === '03') {
      const original = pages[selectedProfile].screens.TK.layers.find(layer => layer.name === name);
      const element = renderLayer(original);
      element.style.left = 0;
      element.style.top = 0;
      element.style.position = 'relative';
      addHit(element, name, () => go(key));
      searchPanel.append(element);
      continue;
    }
    const button = document.createElement('button');
    button.type = 'button';
    button.textContent = key + ' · ' + name;
    if (row) {
      const description = document.createElement('span');
      description.textContent = labels(row)[1]?.text ?? '';
      button.append(description);
    }
    button.addEventListener('click', () => go(key));
    searchPanel.append(button);
  }
  if (!matches.length) {
    const empty = document.createElement('p');
    empty.className = 'empty-results';
    empty.textContent = 'Không tìm thấy chức năng.';
    searchPanel.append(empty);
  }
  stage.append(searchPanel);
}

function selectSlot(layer, element) {
  const slot = layer.name.slice(2);
  const state = pageStates[selectedProfile];
  if (state.filled[slot]) {
    const quantity = [...element.querySelectorAll('.label')].find(label => label.textContent.includes('/'));
    if (quantity) {
      const capacity = quantity.textContent.split('/')[1].trim();
      quantity.textContent = capacity + ' / ' + capacity;
    }
  }
  if (['04', '05'].includes(selectedScreen)) {
    if (selectedSlot === slot) {
      element.style.backgroundColor = '#d9f2ec';
      element.style.boxShadow = 'inset 0 0 0 1.5px #087e72';
    } else if (layer.fill === '#d9f2ec') {
      element.style.backgroundColor = '#fff';
      element.style.boxShadow = 'inset 0 0 0 1.5px #d8e3e8';
    }
  }
  addHit(element, 'Ô ' + slot, () => {
    selectedSlot = slot;
    showScreen(selectedProfile, selectedScreen);
    stage.querySelector('[aria-label="Ô ' + slot + '"]')?.focus();
  }, selectedSlot === slot);
}

function replaceLabel(element, original, value) {
  const label = [...element.querySelectorAll('.label')].find(item => item.textContent === original);
  if (label) label.textContent = value;
}

function chooseProduct(layer, element) {
  const slot = layer.children.find(child => /^[A-Z]\d\d$/.test(child.name))?.name;
  const initialPrice = labels(layer)[1]?.text ?? '';
  const price = pageStates[selectedProfile].prices[slot] ?? initialPrice;
  const product = { name: layer.name, price };
  replaceLabel(element, initialPrice, price);
  addHit(element, layer.name, () => {
    selectedProduct = product;
    showScreen(selectedProfile, 'BH');
  }, selectedProduct?.name === layer.name);
}

function handleWorkButton(name) {
  const state = pageStates[selectedProfile];
  const read = label => stage.querySelector('input[aria-label="' + label + '"]')?.value.trim() ?? '';
  if (name === 'Đổi mật khẩu') {
    const current = read('Mật khẩu hiện tại');
    const next = read('Mật khẩu mới');
    if (!current || !/^\d{8}$/.test(next) || next !== read('Nhập lại mật khẩu mới')) {
      notify(name, 'Nhập mật khẩu hiện tại và hai lần mật khẩu mới gồm 8 chữ số.');
      return;
    }
    for (const input of stage.querySelectorAll('input[type=password]')) input.value = '';
  }
  if (name === 'Xóa dữ liệu vận hành' && read('Xác nhận mã máy') !== pages[selectedProfile].name.split(' · ')[0]) {
    notify(name, 'Nhập đúng mã máy để thử bước xác nhận.');
    return;
  }
  if (name === 'Lưu giá') {
    const digits = read('Giá bán mới (₫)').replace(/\./g, '');
    if (!/^\d{1,9}$/.test(digits)) {
      notify(name, 'Nhập giá bán bằng số.');
      return;
    }
    const price = Number(digits).toLocaleString('vi-VN') + ' ₫';
    if (state.choices['03'] === 1) {
      const slots = stockSlots();
      const first = slots.indexOf(stage.querySelector('#range-start').value);
      const last = slots.indexOf(stage.querySelector('#range-end').value);
      if (first > last) {
        notify(name, 'Chọn ô cuối nằm sau hoặc trùng ô đầu.');
        return;
      }
      for (const slot of slots.slice(first, last + 1)) state.prices[slot] = price;
    } else {
      state.prices[selectedSlot] = price;
    }
  }
  if (name === 'Làm đầy hàng') state.filled[selectedSlot] = true;
  if (name === 'Xác nhận đặt về 0 ₫') go('07');
  if (name === 'Lưu giá' || name === 'Làm đầy hàng') showScreen(selectedProfile, selectedScreen);
  if (name === 'Lưu ảnh quảng cáo') {
    const url = read('Đường dẫn ảnh quảng cáo');
    if (!/^https:\/\/[^\s]+$/i.test(url)) {
      notify(name, 'Nhập đường dẫn ảnh bắt đầu bằng https://.');
      return;
    }
    state.fields['24B/Đường dẫn ảnh quảng cáo'] = url;
    go('24B');
  }
  if (name === 'Xóa dữ liệu qua hỗ trợ') {
    go('23');
    return;
  }
  if (name === 'Hoàn tất lắp đặt') navigate(machineProfile, '00');
  notify(name, 'Đã thực hiện thao tác trong bản xem trước.', true);
}

function wireLayer(layer, element) {
  const { name } = layer;
  const screen = selectedScreen;
  const state = pageStates[selectedProfile];
  const primary = layer.box[1] >= 1114;

  if (name === 'Quay lại') return addHit(element, name, () => goBack());
  if (screen === '00' && name in mainRoutes) return addHit(element, name, () => go(mainRoutes[name]));
  if (screen === '00' && name === 'Quảng cáo') return addHit(element, name, () => go('24'));
  if (screen === '00' && name === 'Lắp đặt máy mới') {
    return addHit(element, name, () => navigate(setupPage, setupSteps[0]));
  }
  if (screen === '00' && name === 'Máy đang dùng mật khẩu mặc định') {
    return addHit(element, 'Đổi mật khẩu', () => go('21'));
  }
  if (screen.startsWith('G') && name in detailRoutes) return addHit(element, name, () => go(detailRoutes[name]));
  if (screen === '00' && name === 'Tìm kiếm') {
    return addHit(element, 'Tìm theo số hoặc tên mục', () => {
      search = '';
      go('TK');
      stage.querySelector('input')?.focus();
    });
  }
  if (screen === 'TK' && name === 'Tìm kiếm') {
    return addField(layer, element, value => { search = value; updateSearch(); });
  }
  if (screen === 'TK' && name in detailRoutes) {
    element.hidden = true;
    return;
  }
  if (screen === '27' && name === 'Tìm kiếm') return addField(layer, element, showLog);
  if (screen === '27' && name === 'Nhật ký trống' && state.events.length) {
    element.hidden = true;
    queueMicrotask(() => showLog(''));
    return;
  }
  if (['02', '02B', '03', '01'].includes(screen) && name === 'Chọn chế độ') return wireTabs(layer, element);
  if (screen === '02' && name === 'Danh sách sản phẩm') return wireStockList(layer, element);
  if (['02', '02B'].includes(screen) && name === 'Cài giá') return addHit(element, name, () => go('03'));
  if (screen === '03' && name === 'Bàn phím số') return wireKeypad(layer, element);
  if (screen === '03' && name === 'Chi tiết') return displayCurrentPrice(element);
  if (screen === '01' && name === 'Doanh thu hôm nay' && state.choices['01'] === 1) {
    const details = pages[selectedProfile].screens['01'].layers.find(item => item.name === 'Chi tiết');
    replaceLabel(element, 'Doanh thu hôm nay', 'Doanh thu lũy kế');
    replaceLabel(element, labels(layer)[1].text, labels(details)[1].text);
  }
  if (screen === 'Bước 6' && name === 'Chi tiết') return wireSetupPayment(layer, element);
  if (screen === 'Bước 7' && name === 'Chi tiết') return showSetupSummary(element);
  if (name.startsWith('Ô ') && ['02B', '04', '05'].includes(screen)) return selectSlot(layer, element);
  if (['04', '05'].includes(screen) && name === 'Chi tiết') replaceLabel(element, 'A01', selectedSlot);
  if (name.startsWith('Xóa hộp tiền') && screen === '01') return addHit(element, name, () => go('07'));
  if (name === 'Đặt bộ đếm về 0') return addHit(element, name, () => go('07B'));
  if (name === 'Xem màn hình máy') return addHit(element, name, () => go('BH'));
  if (screen === 'BH' && primary) {
    const label = labels(layer)[0]?.text;
    if (!checkoutLabels.includes(label)) return;
    if (!selectedProduct) return;
    element.style.backgroundColor = '#087e72';
    const text = element.querySelector('.label');
    text.style.color = '#fff';
    text.textContent = 'Tiếp tục · ' + selectedProduct.price;
    return addHit(element, 'Tiếp tục mua hàng', () => notify(
      selectedProduct.name, 'Giá ' + selectedProduct.price + '. Đây là lượt mua mô phỏng.'
    ));
  }
  if (screen === 'BH' && labels(layer)[1]?.text.endsWith('₫')) return chooseProduct(layer, element);
  if (name === 'Tiếp tục' && selectedProfile === setupPage) return addHit(element, name, nextSetupStep);
  if (inputLabels.has(name) && labels(layer).length === 1) return addField(layer, element);
  if (name in dropdownOptions && labels(layer).length === 1) return addDropdown(layer, element);
  if (['Thẻ nội bộ', 'Visa / thẻ ngân hàng', 'Mã QR'].includes(name) && labels(layer).length > 1) return wireToggle(layer, element);
  if (workButtons.has(name) && labels(layer).length === 1) return addHit(element, name, () => handleWorkButton(name));
}

function addDropdown(layer, element) {
  const state = pageStates[selectedProfile];
  const key = fieldKey(layer.name);
  const initial = labels(layer)[0].text;
  const options = [...new Set([initial, ...dropdownOptions[layer.name]])];
  const select = document.createElement('select');
  select.className = 'field';
  select.setAttribute('aria-label', layer.name);
  select.replaceChildren(...options.map(value => new Option(value, value)));
  select.value = state.fields[key] ?? initial;
  select.addEventListener('change', () => { state.fields[key] = select.value; });
  element.replaceChildren(select);
}

function wireToggle(layer, element) {
  const state = pageStates[selectedProfile];
  const key = fieldKey(layer.name);
  const initial = labels(layer).find(label => /^Đã (bật|tắt)$/.test(label.text));
  if (!initial) return;
  const enabled = state.choices[key] ?? initial.text === 'Đã bật';
  replaceLabel(element, initial.text, enabled ? 'Đã bật' : 'Đã tắt');
  addHit(element, layer.name, () => {
    state.choices[key] = !enabled;
    showScreen(selectedProfile, selectedScreen);
  }, enabled);
}

function wireTabs(layer, element) {
  const state = pageStates[selectedProfile];
  const tabs = labels(layer);
  const marker = layer.children.find(child => child.children);
  const active = selectedScreen === '02B' ? 1 : state.choices[selectedScreen] ?? 0;
  const markerElement = element.children[layer.children.indexOf(marker)];
  markerElement.style.left = tabs[active].box[0] + 'px';
  markerElement.style.zIndex = 0;
  tabs.forEach((tab, index) => {
    const tabElement = element.children[layer.children.indexOf(tab)];
    tabElement.style.color = index === active ? '#fff' : '#526977';
    tabElement.style.zIndex = 1;
    addHit(tabElement, tab.text, () => {
      if (selectedScreen === '02' || selectedScreen === '02B') {
        go(index === 0 ? '02' : '02B');
        return;
      }
      state.choices[selectedScreen] = index;
      showScreen(selectedProfile, selectedScreen);
      stage.querySelector('[aria-label="' + tab.text + '"]')?.focus();
    }, index === active);
  });
  element.querySelector('[aria-pressed=true]').style.boxShadow = 'none';
}

function displayCurrentPrice(element) {
  const state = pageStates[selectedProfile];
  const slot = lookupSlot(selectedSlot);
  const details = [...element.querySelectorAll('.label')];
  const values = details.filter((_, index) => index % 2 === 1);
  if (values.length < 3) return;
  values[0].textContent = selectedSlot;
  values[1].textContent = slot?.product ?? '—';
  values[2].textContent = state.prices[selectedSlot] ?? slot?.price ?? '—';
  if (state.choices['03'] !== 1) return;
  const range = [
    ['range-start', 'Từ ô', selectedSlot],
    ['range-end', 'Đến ô', stockSlots().at(-1)],
  ];
  range.forEach(([id, label, fallback], index) => {
    const select = document.createElement('select');
    select.className = 'range-select';
    select.id = id;
    select.setAttribute('aria-label', label);
    select.replaceChildren(...stockSlots().map(value => new Option(value, value)));
    select.value = state.fields[id] ?? fallback;
    select.addEventListener('change', () => { state.fields[id] = select.value; });
    details[index * 2].textContent = label;
    values[index].replaceChildren(select);
  });
  details[4].textContent = 'Phạm vi';
  values[2].textContent = 'Các ô trong dải đã chọn';
}

function stockSlots() {
  return pages[selectedProfile].screens['02B'].layers
    .filter(layer => layer.name.startsWith('Ô ') && layer.children)
    .map(layer => layer.name.slice(2));
}

function lookupSlot(slot) {
  const catalogue = pages[selectedProfile].screens['02'].layers.find(layer => layer.name === 'Danh sách sản phẩm');
  const entries = labels(catalogue);
  const index = entries.findIndex(label => label.text === slot);
  if (index < 0) return undefined;
  return { product: entries[index + 1].text, price: entries[index + 2].text };
}

function wireStockList(layer, element) {
  const entries = labels(layer);
  const state = pageStates[selectedProfile];
  entries.forEach((label, index) => {
    if (!/^[A-Z]\d\d$/.test(label.text)) return;
    const position = layer.children.indexOf(label);
    const stock = entries[index + 3];
    const price = element.children[layer.children.indexOf(entries[index + 2])];
    if (state.prices[label.text]) price.textContent = state.prices[label.text];
    if (state.filled[label.text] && stock?.text.includes('/')) {
      const quantity = element.children[layer.children.indexOf(stock)];
      const capacity = stock.text.split('/')[1].trim();
      quantity.textContent = capacity + ' / ' + capacity;
    }
    addHit(element.children[position], 'Chọn ô ' + label.text, () => {
      selectedSlot = label.text;
      go('03');
    });
  });
  const pager = layer.children.find(child => child.name === 'next');
  if (pager) {
    addHit(element.children[layer.children.indexOf(pager)], 'Xem các ô còn lại', () => go('02B'));
  }
}

function wireKeypad(layer, element) {
  layer.children.forEach((key, index) => {
    if (!key.name.startsWith('Phím ')) return;
    const digit = key.name.slice(5);
    addHit(element.children[index], key.name, () => {
      const input = stage.querySelector('[aria-label="Giá bán mới (₫)"]');
      const digits = input.value.replace(/\D/g, '');
      const next = digit === 'Xóa' ? digits.slice(0, -1) : (digits + digit).slice(0, 9);
      input.value = next ? Number(next).toLocaleString('vi-VN') : '';
      input.dispatchEvent(new Event('input'));
    });
  });
}

function showLog(query) {
  stage.querySelector('.search-results')?.remove();
  const events = pageStates[selectedProfile].events.filter(entry => normalize(entry).includes(normalize(query.trim())));
  const log = document.createElement('div');
  log.className = 'search-results';
  for (const event of events) {
    const entry = document.createElement('p');
    entry.textContent = event;
    log.append(entry);
  }
  stage.append(log);
}

function nextSetupStep() {
  const step = setupSteps.indexOf(selectedScreen);
  if (step === 0) {
    const [password, confirmation] = [...stage.querySelectorAll('input')].map(input => input.value);
    if (!/^\d{8}$/.test(password) || password !== confirmation) {
      notify('Mật khẩu kỹ thuật', 'Nhập cùng một mật khẩu gồm 8 chữ số ở cả hai ô.');
      return;
    }
  }
  if (step === 2) {
    const counts = [...stage.querySelectorAll('input')].map(input => Number(input.value));
    if (counts.some(count => !Number.isSafeInteger(count) || count < 1)) {
      notify('Cấu hình kệ', 'Nhập số nguyên dương cho số tầng và số ô mỗi tầng.');
      return;
    }
  }
  go(setupSteps[step + 1]);
}

function wireSetupPayment(layer, element) {
  const state = pageStates[setupPage];
  const rows = labels(layer);
  rows.forEach((label, index) => {
    if (index % 2 !== 0 || !rows[index + 1]?.text.startsWith('Đã ')) return;
    const value = rows[index + 1];
    const target = element.children[layer.children.indexOf(value)];
    const enabled = state.choices[label.text] ?? value.text === 'Đã bật';
    target.textContent = enabled ? 'Đã bật' : 'Đã tắt';
    addHit(target, label.text, () => {
      state.choices[label.text] = !enabled;
      showScreen(setupPage, selectedScreen);
    }, enabled);
  });
}

function showSetupSummary(element) {
  const { fields, choices } = pageStates[setupPage];
  const rows = [...element.querySelectorAll('.label')];
  const floors = Number(fields['Bước 3/Số tầng'] ?? 3);
  const columns = Number(fields['Bước 3/Số ô mỗi tầng'] ?? 4);
  const methods = [['Thẻ nội bộ', true], ['Thẻ ngân hàng (Visa)', true], ['Mã QR', false]]
    .filter(([label, fallback]) => choices[label] ?? fallback)
    .map(([label]) => label === 'Thẻ ngân hàng (Visa)' ? 'Visa' : label);
  rows[1].textContent = fields['Bước 2/Mã máy'] ?? 'VM006';
  rows[3].textContent = floors + ' tầng · ' + floors * columns + ' ô';
  rows[5].textContent = fields['Bước 4/Cấp địa chỉ IP'] === 'Tĩnh' ? 'IP tĩnh' : 'DHCP';
  rows[7].textContent = methods.length ? methods.join(' và ') : 'Đang tắt';
  rows[9].textContent = fields['Bước 5/Múi giờ'] ?? 'Việt Nam (UTC+07:00)';
}

profiles.replaceChildren(...pages.map((page, index) => new Option(page.name, index)));
profiles.addEventListener('change', () => {
  const profile = Number(profiles.value);
  selectedSlot = 'A01';
  navigate(profile, profile === setupPage ? setupSteps[0] : '00');
});
screens.addEventListener('change', () => go(screens.value));
back.addEventListener('click', returnToPreviousScreen);
fullscreen.hidden = !document.fullscreenEnabled;
fullscreen.addEventListener('click', async () => {
  try {
    if (document.fullscreenElement) await document.exitFullscreen();
    else await device.requestFullscreen();
  } catch {
    notify('Toàn màn hình', 'Trình duyệt không thể mở chế độ toàn màn hình.');
  }
});
window.addEventListener('hashchange', readRoute);
window.addEventListener('resize', fitStage);
window.visualViewport?.addEventListener('resize', fitStage);
document.addEventListener('fullscreenchange', fitStage);
readRoute();
