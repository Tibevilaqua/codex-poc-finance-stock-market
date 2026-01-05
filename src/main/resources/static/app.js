const form = document.getElementById("search-form");
const input = document.getElementById("ticker-input");
const button = document.getElementById("search-btn");
const status = document.getElementById("status");
const title = document.getElementById("result-title");
const subtitle = document.getElementById("result-subtitle");
const chartCanvas = document.getElementById("revenue-chart");
const themeToggle = document.getElementById("theme-toggle");

let chartInstance = null;

const formatter = new Intl.NumberFormat("en-AU", {
  style: "currency",
  currency: "AUD",
  maximumFractionDigits: 0,
});

function getCssValue(name) {
  return getComputedStyle(document.documentElement).getPropertyValue(name).trim();
}

function setLoading(isLoading) {
  button.disabled = isLoading;
  input.disabled = isLoading;
  status.classList.remove("error");
  status.textContent = isLoading ? "Loading revenue and liabilities..." : "";
}

function setError(message) {
  status.classList.add("error");
  status.textContent = message;
}

function renderChart(labels, revenueValues, liabilityValues) {
  if (chartInstance) {
    chartInstance.destroy();
  }

  const isDark = document.documentElement.dataset.theme === "dark";
  const axisColor = isDark ? "#9aa3b2" : "#5b6573";
  const gridColor = isDark ? "rgba(255, 255, 255, 0.08)" : "rgba(16, 18, 22, 0.08)";
  const revenueColor = getCssValue("--chart-revenue");
  const revenueHoverColor = getCssValue("--chart-revenue-hover");
  const liabilityColor = getCssValue("--chart-liability");
  const liabilityHoverColor = getCssValue("--chart-liability-hover");

  chartInstance = new Chart(chartCanvas, {
    type: "bar",
    data: {
      labels,
      datasets: [
        {
          label: "Revenue",
          data: revenueValues,
          borderRadius: 12,
          backgroundColor: revenueColor,
          hoverBackgroundColor: revenueHoverColor,
        },
        {
          label: "Total liabilities",
          data: liabilityValues,
          borderRadius: 12,
          backgroundColor: liabilityColor,
          hoverBackgroundColor: liabilityHoverColor,
        },
      ],
    },
    options: {
      responsive: true,
      maintainAspectRatio: false,
      plugins: {
        legend: {
          display: false,
        },
        tooltip: {
          callbacks: {
            label: (context) => {
              const value = context.parsed.y;
              if (value === null || Number.isNaN(value)) {
                return ` ${context.dataset.label}: n/a`;
              }
              return ` ${context.dataset.label}: ${formatter.format(value)}`;
            },
          },
        },
      },
      scales: {
        x: {
          grid: {
            display: false,
          },
          ticks: {
            color: axisColor,
          },
        },
        y: {
          grid: {
            color: gridColor,
          },
          ticks: {
            callback: (value) => formatter.format(value),
            color: axisColor,
          },
        },
      },
    },
  });
}

async function fetchRevenue(ticker) {
  const response = await fetch(`/api/revenue/${encodeURIComponent(ticker)}`);
  if (!response.ok) {
    if (response.status === 404) {
      throw new Error("Ticker not found. Check the code and try again.");
    }
    if (response.status === 400) {
      throw new Error("Invalid ticker. Use letters/numbers only, e.g. BHP.");
    }
    throw new Error("Yahoo Finance is unavailable right now. Try again shortly.");
  }
  return response.json();
}

form.addEventListener("submit", async (event) => {
  event.preventDefault();
  const ticker = input.value.trim();
  if (!ticker) {
    setError("Enter a ticker to search.");
    return;
  }

  setLoading(true);
  try {
    const data = await fetchRevenue(ticker);
    const items = data.items || [];
    const labels = items.map((item) => item.fiscalYear);
    const revenues = items.map((item) => item.revenue);
    const liabilities = items.map((item) =>
      item.totalLiabilities === undefined ? null : item.totalLiabilities
    );

    title.textContent = `${data.ticker} revenue and liabilities`;
    subtitle.textContent = "Latest three fiscal years, sorted newest first.";
    renderChart(labels, revenues, liabilities);
  } catch (error) {
    setError(error.message);
  } finally {
    setLoading(false);
  }
});

function applyTheme(theme) {
  document.documentElement.dataset.theme = theme;
  themeToggle.setAttribute("aria-pressed", theme === "dark");
  themeToggle.textContent = theme === "dark" ? "Light mode" : "Dark mode";
  if (chartInstance) {
    const data = chartInstance.data;
    renderChart(data.labels, data.datasets[0].data);
  }
}

const savedTheme = localStorage.getItem("theme");
if (savedTheme === "dark" || savedTheme === "light") {
  applyTheme(savedTheme);
}

themeToggle.addEventListener("click", () => {
  const nextTheme =
    document.documentElement.dataset.theme === "dark" ? "light" : "dark";
  localStorage.setItem("theme", nextTheme);
  applyTheme(nextTheme);
});
