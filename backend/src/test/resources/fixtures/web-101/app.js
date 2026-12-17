const products = [
  { id: 1, name: '无线耳机', price: 199, category: 'digital' },
  { id: 2, name: '机械键盘', price: 399, category: 'digital' },
  { id: 3, name: 'Spring 实战', price: 79, category: 'book' },
  { id: 4, name: '数据库系统概论', price: 59, category: 'book' },
  { id: 5, name: '显示器', price: 899, category: 'digital' },
  { id: 6, name: '算法导论', price: 109, category: 'book' }
]

const grid = document.getElementById('product-grid')
const emptyState = document.getElementById('empty-state')
const searchInput = document.getElementById('search-input')
const filters = document.getElementById('filters')
const cartCount = document.getElementById('cart-count')
const cartList = document.getElementById('cart-list')

let keyword = ''
let category = 'all'
let cart = []

function render() {
  const list = products.filter((p) => {
    const matchKeyword = !keyword || p.name.toLowerCase().includes(keyword.toLowerCase())
    const matchCategory = category === 'all' || p.category === category
    return matchKeyword && matchCategory
  })
  grid.innerHTML = list.map((p) => `
    <article class="card">
      <div class="thumb">${p.name.slice(0, 1)}</div>
      <h3>${p.name}</h3>
      <p class="price">￥${p.price}</p>
      <button class="add-cart" data-id="${p.id}">加入购物车</button>
    </article>
  `).join('')
  emptyState.hidden = list.length !== 0
  grid.hidden = list.length === 0
  grid.querySelectorAll('.add-cart').forEach((btn) => {
    btn.addEventListener('click', () => addToCart(Number(btn.dataset.id)))
  })
}

function addToCart(id) {
  const product = products.find((p) => p.id === id)
  cart.push(product)
  cartCount.textContent = String(cart.length)
  cartList.innerHTML = cart.map((p) => `<li>${p.name} · ￥${p.price}</li>`).join('')
}

searchInput.addEventListener('input', () => {
  keyword = searchInput.value.trim()
  render()
})

filters.addEventListener('click', (event) => {
  const btn = event.target.closest('.filter')
  if (!btn) return
  category = btn.dataset.category
  filters.querySelectorAll('.filter').forEach((b) => b.classList.toggle('active', b === btn))
  render()
})

render()