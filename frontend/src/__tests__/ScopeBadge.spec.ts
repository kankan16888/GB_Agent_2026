import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import ScopeBadge from '../components/ScopeBadge.vue'

describe('ScopeBadge', () => {
  it('shows store and category counts', () => {
    const wrapper = mount(ScopeBadge, {
      props: { stores: ['S001', 'S002', 'S003'], categories: ['C100', 'C110'] }
    })
    expect(wrapper.text()).toContain('门店 3')
    expect(wrapper.text()).toContain('品类 2')
  })

  it('shows tenant-wide marker for admins', () => {
    const wrapper = mount(ScopeBadge, { props: { all: true } })
    expect(wrapper.text()).toContain('全部（租户）')
  })
})
