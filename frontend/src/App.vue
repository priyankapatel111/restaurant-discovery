<script setup>
import { onMounted, reactive, ref } from 'vue';
import {
  createRestaurant,
  getRestaurantById,
  naturalLanguageSearch,
  searchRestaurants
} from './api/restaurants';

const PAGE_SIZE = 20;

const mode = ref('natural');
const activeMode = ref('natural');
const query = ref('Best restaurants in Gurgaon with North Indian Food');

const filters = reactive({
  name: '',
  city: 'Gurgaon',
  cuisine: '',
  minRating: null,
  maxCostForTwo: null,
  currency: 'INR',
  maxDistanceKm: null,
  sort: 'rating',
  order: 'desc'
});

const latitude = ref(null);
const longitude = ref(null);

const results = ref([]);
const total = ref(0);
const page = ref(0);
const hasNext = ref(false);
const nextPage = ref(null);

const loading = ref(false);
const loadingMore = ref(false);
const error = ref('');
const statusMessage = ref('');
const parsedSummary = ref('');

// Detail modal state
const selectedRestaurant = ref(null);
const detailLoading = ref(false);

// Create modal state
const showCreateModal = ref(false);
const createSubmitting = ref(false);
const createError = ref('');
const newRestaurant = reactive({
  name: '',
  address: '',
  city: '',
  country: 'India',
  cuisinesText: '',
  averageCostForTwo: 600,
  currency: 'Indian Rupees(Rs.)',
  priceRange: 2,
  averageRating: 4.2,
  votes: 10,
  latitude: null,
  longitude: null,
  tableBooking: false,
  onlineDelivery: true
});

onMounted(() => {
  runNaturalSearch(false);
});

function applyPageResponse(res, append) {
  results.value = append ? [...results.value, ...res.results] : res.results;
  total.value = res.total;
  page.value = res.page;
  hasNext.value = Boolean(res.hasNext && res.nextPage !== null && res.nextPage !== undefined);
  nextPage.value = hasNext.value ? res.nextPage : null;
}

async function runNaturalSearch(append = false) {
  const trimmed = query.value.trim();
  if (!trimmed) {
    error.value =
      'Please enter a search query (e.g., "Best restaurants in Gurgaon with South Indian Food").';
    return;
  }

  const targetPage = append && nextPage.value !== null ? nextPage.value : 0;
  if (append) {
    loadingMore.value = true;
  } else {
    loading.value = true;
  }
  error.value = '';
  statusMessage.value = '';

  try {
    const res = await naturalLanguageSearch({
      q: trimmed,
      latitude: latitude.value ?? undefined,
      longitude: longitude.value ?? undefined,
      page: targetPage,
      limit: PAGE_SIZE
    });
    activeMode.value = 'natural';
    applyPageResponse(res, append);
    const p = res.parsed || {};
    parsedSummary.value = `${p.city ?? 'any city'} · ${p.cuisine ?? 'any cuisine'} · sorted by ${p.sort ?? 'rating'} (${p.order ?? 'desc'})`;
  } catch (err) {
    error.value = err.message || 'Could not load restaurants.';
  } finally {
    loading.value = false;
    loadingMore.value = false;
  }
}

async function runFilteredSearch(append = false) {
  if (
    filters.minRating !== null &&
    filters.minRating !== '' &&
    (filters.minRating < 0 || filters.minRating > 5)
  ) {
    error.value = 'Min rating must be between 0 and 5.';
    return;
  }
  if (filters.maxCostForTwo !== null && filters.maxCostForTwo !== '' && filters.maxCostForTwo < 1) {
    error.value = 'Max cost for two must be 1 or greater.';
    return;
  }
  if (
    ((filters.maxCostForTwo !== null && filters.maxCostForTwo !== '') || filters.sort === 'cost') &&
    !filters.currency
  ) {
    error.value = 'Please select a currency when filtering or sorting by cost.';
    return;
  }
  if (
    filters.maxDistanceKm !== null &&
    filters.maxDistanceKm !== '' &&
    (latitude.value === null || longitude.value === null)
  ) {
    error.value = 'Max distance requires your location. Click "Use my location" first.';
    return;
  }
  if (filters.sort === 'distance' && (latitude.value === null || longitude.value === null)) {
    error.value = 'Sorting by distance requires your location. Click "Use my location" first.';
    return;
  }

  const targetPage = append && nextPage.value !== null ? nextPage.value : 0;
  if (append) {
    loadingMore.value = true;
  } else {
    loading.value = true;
  }
  error.value = '';
  statusMessage.value = '';

  try {
    const res = await searchRestaurants({
      name: filters.name,
      city: filters.city,
      cuisine: filters.cuisine,
      minRating: filters.minRating,
      maxCostForTwo: filters.maxCostForTwo,
      currency: filters.currency,
      maxDistanceKm: filters.maxDistanceKm,
      sort: filters.sort,
      order: filters.order,
      latitude: latitude.value,
      longitude: longitude.value,
      page: targetPage,
      limit: PAGE_SIZE
    });
    activeMode.value = 'filters';
    applyPageResponse(res, append);
    parsedSummary.value = 'Structured filter query';
  } catch (err) {
    error.value = err.message || 'Could not load restaurants.';
  } finally {
    loading.value = false;
    loadingMore.value = false;
  }
}

function loadMore() {
  if (!hasNext.value || nextPage.value === null || loading.value || loadingMore.value) {
    return;
  }
  if (activeMode.value === 'natural') {
    runNaturalSearch(true);
  } else {
    runFilteredSearch(true);
  }
}

function resetFilters() {
  filters.name = '';
  filters.city = '';
  filters.cuisine = '';
  filters.minRating = null;
  filters.maxCostForTwo = null;
  filters.currency = 'INR';
  filters.maxDistanceKm = null;
  filters.sort = 'rating';
  filters.order = 'desc';
  runFilteredSearch(false);
}

function useMyLocation() {
  if (!navigator.geolocation) {
    error.value = 'Geolocation is not supported by this browser.';
    return;
  }
  error.value = '';
  navigator.geolocation.getCurrentPosition(
    (pos) => {
      latitude.value = Number(pos.coords.latitude.toFixed(6));
      longitude.value = Number(pos.coords.longitude.toFixed(6));
      if (mode.value === 'natural') {
        runNaturalSearch(false);
      } else {
        runFilteredSearch(false);
      }
    },
    () => {
      error.value = 'Location permission was not granted.';
    }
  );
}

async function openDetail(id) {
  detailLoading.value = true;
  error.value = '';
  try {
    selectedRestaurant.value = await getRestaurantById(id);
  } catch (err) {
    error.value = err.message || 'Could not load restaurant details.';
  } finally {
    detailLoading.value = false;
  }
}

async function submitCreate() {
  createError.value = '';
  if (
    !newRestaurant.name.trim() ||
    !newRestaurant.address.trim() ||
    !newRestaurant.city.trim() ||
    !newRestaurant.country.trim()
  ) {
    createError.value = 'Name, address, city, and country are required.';
    return;
  }
  const hasLat = newRestaurant.latitude !== null && newRestaurant.latitude !== '';
  const hasLon = newRestaurant.longitude !== null && newRestaurant.longitude !== '';
  if (hasLat !== hasLon) {
    createError.value = 'Provide both latitude and longitude, or leave both blank.';
    return;
  }

  createSubmitting.value = true;
  try {
    const cuisines = newRestaurant.cuisinesText
      .split(',')
      .map((c) => c.trim())
      .filter(Boolean);

    const created = await createRestaurant({
      name: newRestaurant.name.trim(),
      address: newRestaurant.address.trim(),
      city: newRestaurant.city.trim(),
      country: newRestaurant.country.trim(),
      cuisines,
      averageCostForTwo: newRestaurant.averageCostForTwo
        ? Number(newRestaurant.averageCostForTwo)
        : null,
      currency: newRestaurant.currency.trim() || 'Indian Rupees(Rs.)',
      priceRange: Number(newRestaurant.priceRange) || 2,
      averageRating: Number(newRestaurant.averageRating) || 0,
      votes: Number(newRestaurant.votes) || 0,
      latitude: hasLat ? Number(newRestaurant.latitude) : null,
      longitude: hasLon ? Number(newRestaurant.longitude) : null,
      tableBooking: newRestaurant.tableBooking,
      onlineDelivery: newRestaurant.onlineDelivery,
      deliveringNow: newRestaurant.onlineDelivery,
      switchToOrderMenu: false
    });

    showCreateModal.value = false;
    statusMessage.value = `Created "${created.name}" (${created.city}).`;
    newRestaurant.name = '';
    newRestaurant.address = '';
    newRestaurant.cuisinesText = '';
    if (activeMode.value === 'natural') {
      runNaturalSearch(false);
    } else {
      runFilteredSearch(false);
    }
  } catch (err) {
    createError.value = err.message || 'Failed to create restaurant.';
  } finally {
    createSubmitting.value = false;
  }
}
</script>

<template>
  <div class="page">
    <header class="hero">
      <div>
        <p class="eyebrow">BiteExpress · MongoDB PoC / PoV</p>
        <h1>Restaurant discovery</h1>
        <p class="subtitle">
          Simple Vue 3 UI backed by Spring Boot &amp; MongoDB filtering, ranking, geospatial search,
          and natural-language query parsing.
        </p>
      </div>
      <div class="hero-actions">
        <button class="secondary" @click="useMyLocation">Use my location</button>
        <button @click="showCreateModal = true">+ Add restaurant</button>
      </div>
    </header>

    <section class="search-panel">
      <div class="tabs">
        <button :class="{ active: mode === 'natural' }" @click="mode = 'natural'">
          Natural language
        </button>
        <button :class="{ active: mode === 'filters' }" @click="mode = 'filters'">
          Structured filters
        </button>
      </div>

      <div v-if="mode === 'natural'" class="search-row">
        <input
          v-model="query"
          @keyup.enter="runNaturalSearch(false)"
          placeholder="e.g. Best restaurants in Gurgaon with South Indian Food"
        />
        <button :disabled="loading" @click="runNaturalSearch(false)">
          {{ loading ? 'Searching…' : 'Search' }}
        </button>
      </div>

      <div v-else>
        <div class="grid">
          <label>Name <input v-model="filters.name" placeholder="e.g. Haldiram" /></label>
          <label>City <input v-model="filters.city" placeholder="Gurgaon" /></label>
          <label>Cuisine <input v-model="filters.cuisine" placeholder="South Indian" /></label>
          <label
            >Min rating
            <input type="number" min="0" max="5" step="0.1" v-model.number="filters.minRating"
          /></label>
          <label
            >Max cost for two <input type="number" min="1" v-model.number="filters.maxCostForTwo"
          /></label>
          <label
            >Currency
            <select v-model="filters.currency">
              <option value="">Any</option>
              <option value="INR">INR (Rs.)</option>
              <option value="USD">USD ($)</option>
              <option value="GBP">GBP (£)</option>
              <option value="AED">AED</option>
              <option value="BRL">BRL (R$)</option>
            </select>
          </label>
          <label
            >Max distance (km)
            <input type="number" min="0" step="0.5" v-model.number="filters.maxDistanceKm"
          /></label>
          <label
            >Sort
            <select v-model="filters.sort">
              <option value="rating">Rating</option>
              <option value="name">Name</option>
              <option value="city">City</option>
              <option value="cuisines">Cuisines</option>
              <option value="cost">Cost</option>
              <option value="distance">Distance</option>
            </select>
          </label>
          <label
            >Order
            <select v-model="filters.order">
              <option value="desc">Descending</option>
              <option value="asc">Ascending</option>
            </select>
          </label>
        </div>
        <div class="filter-actions">
          <button :disabled="loading" @click="runFilteredSearch(false)">
            {{ loading ? 'Searching…' : 'Apply filters' }}
          </button>
          <button class="secondary" :disabled="loading" @click="resetFilters">Reset</button>
        </div>
      </div>

      <p v-if="parsedSummary" class="parsed">Parsed / access pattern: {{ parsedSummary }}</p>
      <p v-if="latitude !== null && longitude !== null" class="location-pill">
        Location active: {{ latitude }}, {{ longitude }}
      </p>
    </section>

    <div v-if="error" class="error" role="alert">{{ error }}</div>
    <div v-if="statusMessage" class="success" role="status">{{ statusMessage }}</div>
    <div v-if="loading" class="loading">Searching MongoDB…</div>

    <section class="results-head">
      <strong>Showing {{ results.length }} of {{ total }} restaurants</strong>
      <span>Click any card for full details · Distance appears when location is set.</span>
    </section>

    <div v-if="!loading && results.length === 0" class="empty">
      No restaurants matched your query. Try broadening your filters or city.
    </div>

    <main v-else class="results">
      <article
        v-for="restaurant in results"
        :key="restaurant.id"
        class="card"
        @click="openDetail(restaurant.id)"
      >
        <div class="card-top">
          <div>
            <h2>{{ restaurant.name }}</h2>
            <p>{{ restaurant.city }}, {{ restaurant.country }}</p>
          </div>
          <span class="rating">★ {{ Number(restaurant.averageRating ?? 0).toFixed(1) }}</span>
        </div>
        <p class="address">{{ restaurant.address }}</p>
        <div class="chips">
          <span v-for="c in restaurant.cuisines" :key="c">{{ c }}</span>
        </div>
        <p
          v-if="restaurant.distanceKm !== null && restaurant.distanceKm !== undefined"
          class="distance"
        >
          {{ Number(restaurant.distanceKm).toFixed(2) }} km away
        </p>
      </article>
    </main>

    <div v-if="hasNext && nextPage !== null" class="load-more-wrap">
      <button class="secondary load-more" :disabled="loadingMore || loading" @click="loadMore">
        {{ loadingMore ? 'Loading more…' : 'Load More' }}
      </button>
    </div>

    <!-- Restaurant Detail Modal -->
    <div
      v-if="selectedRestaurant || detailLoading"
      class="modal-backdrop"
      @click.self="selectedRestaurant = null"
    >
      <div class="modal">
        <div class="modal-head">
          <h3>{{ detailLoading ? 'Loading…' : selectedRestaurant.name }}</h3>
          <button class="close-btn" @click="selectedRestaurant = null">Close</button>
        </div>
        <div v-if="selectedRestaurant">
          <p class="subtitle">
            {{ selectedRestaurant.address }} · {{ selectedRestaurant.city }},
            {{ selectedRestaurant.country }}
          </p>
          <div class="chips">
            <span v-for="c in selectedRestaurant.cuisines" :key="c">{{ c }}</span>
          </div>
          <div class="detail-grid">
            <div>
              <strong>Rating</strong>★ {{ selectedRestaurant.averageRating }} ({{
                selectedRestaurant.votes
              }}
              votes · {{ selectedRestaurant.ratingText || 'N/A' }})
            </div>
            <div>
              <strong>Cost for two</strong>{{ selectedRestaurant.averageCostForTwo ?? 'N/A' }}
              {{ selectedRestaurant.currency || '' }}
            </div>
            <div>
              <strong>Online delivery</strong>{{ selectedRestaurant.onlineDelivery ? 'Yes' : 'No' }}
            </div>
            <div>
              <strong>Table booking</strong>{{ selectedRestaurant.tableBooking ? 'Yes' : 'No' }}
            </div>
            <div>
              <strong>Locality</strong
              >{{ selectedRestaurant.localityVerbose || selectedRestaurant.locality || 'N/A' }}
            </div>
            <div>
              <strong>Coordinates</strong>{{ selectedRestaurant.latitude ?? 'N/A' }},
              {{ selectedRestaurant.longitude ?? 'N/A' }}
            </div>
          </div>
        </div>
      </div>
    </div>

    <!-- Create Restaurant Modal -->
    <div v-if="showCreateModal" class="modal-backdrop" @click.self="showCreateModal = false">
      <div class="modal">
        <div class="modal-head">
          <h3>Add Restaurant</h3>
          <button class="close-btn" @click="showCreateModal = false">Close</button>
        </div>
        <div v-if="createError" class="error" style="margin-top: 0; margin-bottom: 12px">
          {{ createError }}
        </div>
        <form class="form-grid" @submit.prevent="submitCreate">
          <label class="full">Name * <input v-model="newRestaurant.name" required /></label>
          <label class="full">Address * <input v-model="newRestaurant.address" required /></label>
          <label>City * <input v-model="newRestaurant.city" required /></label>
          <label>Country * <input v-model="newRestaurant.country" required /></label>
          <label class="full"
            >Cuisines (comma-separated)
            <input v-model="newRestaurant.cuisinesText" placeholder="North Indian, Chinese"
          /></label>
          <label
            >Avg cost for two
            <input type="number" min="1" v-model.number="newRestaurant.averageCostForTwo"
          /></label>
          <label
            >Rating (0–5)
            <input
              type="number"
              min="0"
              max="5"
              step="0.1"
              v-model.number="newRestaurant.averageRating"
          /></label>
          <label
            >Latitude
            <input
              type="number"
              step="any"
              min="-90"
              max="90"
              v-model.number="newRestaurant.latitude"
          /></label>
          <label
            >Longitude
            <input
              type="number"
              step="any"
              min="-180"
              max="180"
              v-model.number="newRestaurant.longitude"
          /></label>
          <div class="checkbox-row">
            <label
              ><input type="checkbox" v-model="newRestaurant.onlineDelivery" /> Online
              delivery</label
            >
            <label
              ><input type="checkbox" v-model="newRestaurant.tableBooking" /> Table booking</label
            >
          </div>
          <div
            class="full"
            style="display: flex; justify-content: flex-end; gap: 10px; margin-top: 8px"
          >
            <button type="button" class="secondary" @click="showCreateModal = false">Cancel</button>
            <button type="submit" :disabled="createSubmitting">
              {{ createSubmitting ? 'Saving…' : 'Create restaurant' }}
            </button>
          </div>
        </form>
      </div>
    </div>
  </div>
</template>
