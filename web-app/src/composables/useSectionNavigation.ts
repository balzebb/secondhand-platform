import { onMounted, onUnmounted, readonly, shallowRef, type Ref } from 'vue'

/** Track the section below the sticky header, including async layout changes. */
export function useSectionNavigation(
  sectionIds: readonly string[],
  header: Readonly<Ref<HTMLElement | null>>,
) {
  const activeSection = shallowRef(sectionIds[0] ?? '')
  let frame = 0
  let observer: ResizeObserver | undefined
  let previousOffset = ''

  function update() {
    frame = 0
    const headerBottom = header.value?.getBoundingClientRect().bottom ?? 0
    const offset = Math.ceil(headerBottom + 24)
    document.documentElement.style.setProperty('--section-scroll-offset', `${offset}px`)
    const sections = sectionIds
      .map(id => document.getElementById(id))
      .filter((element): element is HTMLElement => !!element && element.getClientRects().length > 0)
    if (!sections.length) return

    let current = sections[0]!
    for (const section of sections) {
      if (section.getBoundingClientRect().top <= offset + 8) current = section
      else break
    }
    // A short final section may never reach the header before the page ends.
    const page = document.documentElement
    if (window.scrollY > 0 && window.scrollY + window.innerHeight >= page.scrollHeight - 2) {
      current = sections[sections.length - 1]!
    }
    activeSection.value = current.id
  }

  function scheduleUpdate() {
    if (!frame) frame = window.requestAnimationFrame(update)
  }

  onMounted(() => {
    previousOffset = document.documentElement.style.getPropertyValue('--section-scroll-offset')
    window.addEventListener('scroll', scheduleUpdate, { passive: true })
    window.addEventListener('resize', scheduleUpdate)
    window.addEventListener('hashchange', scheduleUpdate)
    observer = new ResizeObserver(scheduleUpdate)
    if (header.value) observer.observe(header.value)
    const main = document.querySelector('main')
    if (main) observer.observe(main)
    scheduleUpdate()
  })

  onUnmounted(() => {
    window.removeEventListener('scroll', scheduleUpdate)
    window.removeEventListener('resize', scheduleUpdate)
    window.removeEventListener('hashchange', scheduleUpdate)
    observer?.disconnect()
    if (frame) window.cancelAnimationFrame(frame)
    if (previousOffset) document.documentElement.style.setProperty('--section-scroll-offset', previousOffset)
    else document.documentElement.style.removeProperty('--section-scroll-offset')
  })

  return { activeSection: readonly(activeSection) }
}
